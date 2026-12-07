import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { flushPromises } from '@vue/test-utils'

const handlers: Record<string, (data?: any) => void> = {}
vi.mock('@/utils/request', () => ({ default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn(), patch: vi.fn() } }))
vi.mock('@/utils/websocket', () => ({
  default: { on: vi.fn((type: string, handler: (data?: any) => void) => { handlers[type] = handler }) }
}))
vi.mock('@/utils/notificationSound', () => ({ playNotificationSound: vi.fn() }))

import request from '@/utils/request'
import { playNotificationSound } from '@/utils/notificationSound'
import { useChannelStore } from '@/stores/channel'
import { cancelUserPreferencesSync, syncUserPreferences, writeUserPreferences } from '@/utils/userPreferences'

const notices: { title: string; body: string }[] = []
const originalNotification = window.Notification
const enabled = { message: true, desktop: true, sound: true, showOnline: true, allowPm: true }
let nextId = 100

beforeEach(() => {
  for (const key of Object.keys(handlers)) delete handlers[key]
  setActivePinia(createPinia())
  localStorage.clear()
  localStorage.setItem('userId', '1')
  localStorage.setItem('im:preferences:1', JSON.stringify(enabled))
  vi.mocked(request.get).mockReset()
  vi.mocked(playNotificationSound).mockReset()
  notices.length = 0
  nextId = 100
  // setup.ts 里的 Notification 桩不可重配置，直接覆盖 writable 的值
  ;(window as any).Notification = Object.assign(
    class { constructor(title: string, options: NotificationOptions) { notices.push({ title, body: options.body || '' }) } },
    { permission: 'granted' })
})

afterEach(() => {
  cancelUserPreferencesSync()
  ;(window as any).Notification = originalNotification
})

// 只初始化频道 store 的监听，模拟直接打开频道页、没有经过消息页的场景
async function openChannels() {
  vi.mocked(request.get).mockResolvedValue({ data: [
    { id: 1, name: '公告栏', conversationId: 11, unreadCount: 0, muted: false },
    { id: 2, name: '已静音', conversationId: 12, unreadCount: 0, muted: true },
  ] } as any)
  const store = useChannelStore()
  await store.fetchChannels()
  store.initWsListener()
  return store
}

function broadcast(conversationId: number, patch: Record<string, unknown> = {}) {
  handlers.message({
    id: nextId++, conversationId, stream: 'BROADCAST', contentType: 'TEXT',
    content: '晚间公告', senderId: 9, senderName: '频道主', ...patch
  })
}

function holdPreferences() {
  localStorage.removeItem('im:preferences:1')
  let resolve!: (response: { data: typeof enabled }) => void
  let reject!: (error: Error) => void
  vi.mocked(request.get).mockReturnValueOnce(new Promise((ok, fail) => { resolve = ok; reject = fail }) as any)
  return { resolve: () => resolve({ data: enabled }), reject: () => reject(new Error('Offline')) }
}

describe('channel store notification', () => {
  it('频道广播经频道监听触发桌面提示和提示音，不依赖消息页', async () => {
    const store = await openChannels()

    broadcast(11)

    expect(notices).toEqual([{ title: '频道主', body: '晚间公告' }])
    expect(playNotificationSound).toHaveBeenCalledTimes(1)
    expect(store.totalBroadcastUnread).toBe(1)
  })

  it('静音频道只累计未读，不提示', async () => {
    const store = await openChannels()

    broadcast(12)

    expect(notices).toEqual([])
    expect(playNotificationSound).not.toHaveBeenCalled()
    expect(store.totalBroadcastUnread).toBe(1)
  })

  it('系统广播只计未读，自己发布的广播不提示也不计未读', async () => {
    const store = await openChannels()

    broadcast(11, { contentType: 'SYSTEM' })
    broadcast(11, { senderId: 1 })

    expect(notices).toEqual([])
    expect(playNotificationSound).not.toHaveBeenCalled()
    expect(store.totalBroadcastUnread).toBe(1)
  })

  it('不带成员昵称的加入系统广播维持原有未读口径且不触发提示', async () => {
    const store = await openChannels()

    broadcast(11, { contentType: 'SYSTEM', content: 'alice 加入了频道', senderId: 9, senderName: undefined })
    broadcast(11, { contentType: 'SYSTEM', content: 'bob 加入了频道', senderId: 1, senderName: undefined })

    expect(notices).toEqual([])
    expect(playNotificationSound).not.toHaveBeenCalled()
    expect(store.totalBroadcastUnread).toBe(1)
  })

  it('全局消息通知关闭时不提示，未读照常累计', async () => {
    localStorage.setItem('im:preferences:1', JSON.stringify({ message: false }))
    const store = await openChannels()

    broadcast(11)

    expect(notices).toEqual([])
    expect(playNotificationSound).not.toHaveBeenCalled()
    expect(store.totalBroadcastUnread).toBe(1)
  })

  it('偏好待返回期间同一广播只进入提示流程一次，多个广播共用同一请求', async () => {
    const store = await openChannels()
    const preferences = holdPreferences()
    const connected = syncUserPreferences()

    broadcast(11, { id: 301 })
    broadcast(11, { id: '301' })
    broadcast(11, { id: 302, content: '次条广播' })
    expect(store.totalBroadcastUnread).toBe(2)
    expect(notices).toEqual([])
    expect(vi.mocked(request.get).mock.calls.filter(([path]) => path === '/user/preferences')).toHaveLength(1)

    preferences.resolve()
    await connected
    await flushPromises()
    broadcast(11, { id: 301 })
    expect(notices.map(notice => notice.body)).toEqual(['晚间公告', '次条广播'])
    expect(playNotificationSound).toHaveBeenCalledTimes(2)
    expect(store.totalBroadcastUnread).toBe(2)
  })

  it('等待偏好期间的频道静音生效，重新取消静音后只提示新广播', async () => {
    const store = await openChannels()
    const preferences = holdPreferences()
    broadcast(11)
    store.onChannelUpdate({ channelId: 1, muted: true })
    preferences.resolve()
    await flushPromises()
    expect(notices).toEqual([])
    expect(playNotificationSound).not.toHaveBeenCalled()

    store.onChannelUpdate({ channelId: 1, muted: false })
    broadcast(11, { content: '取消静音后的广播' })
    expect(notices.map(notice => notice.body)).toEqual(['取消静音后的广播'])
    expect(playNotificationSound).toHaveBeenCalledTimes(1)
    expect(store.totalBroadcastUnread).toBe(2)
  })

  it('迟到的 GET 不覆盖已保存的全局通知设置', async () => {
    await openChannels()
    const preferences = holdPreferences()
    broadcast(11)
    writeUserPreferences({ ...enabled, message: false }, '1')

    preferences.resolve()
    await flushPromises()
    expect(JSON.parse(localStorage.getItem('im:preferences:1')!)).toMatchObject({ message: false })
    expect(notices).toEqual([])
    expect(playNotificationSound).not.toHaveBeenCalled()
  })

  it.each([
    ['切换账号', () => localStorage.setItem('userId', '2')],
    ['退出并重新进入同一账号', cancelUserPreferencesSync]
  ])('%s后迟到的偏好和广播提示被丢弃', async (_name, changeSession) => {
    await openChannels()
    const preferences = holdPreferences()
    broadcast(11)
    changeSession()
    preferences.resolve()
    await flushPromises()

    expect(localStorage.getItem('im:preferences:1')).toBeNull()
    expect(localStorage.getItem('im:preferences:2')).toBeNull()
    expect(notices).toEqual([])
    expect(playNotificationSound).not.toHaveBeenCalled()
  })

  it('偏好请求失败时保留未读，后续请求恢复后仅提示新广播', async () => {
    const store = await openChannels()
    const preferences = holdPreferences()
    broadcast(11)
    preferences.reject()
    await flushPromises()
    expect(notices).toEqual([])

    vi.mocked(request.get).mockResolvedValueOnce({ data: enabled } as any)
    broadcast(11, { content: '网络恢复后的广播' })
    await flushPromises()
    expect(notices.map(notice => notice.body)).toEqual(['网络恢复后的广播'])
    expect(playNotificationSound).toHaveBeenCalledTimes(1)
    expect(store.totalBroadcastUnread).toBe(2)
  })
})

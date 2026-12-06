import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

const handlers: Record<string, (data?: any) => void> = {}
vi.mock('@/utils/request', () => ({ default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn(), patch: vi.fn() } }))
vi.mock('@/utils/websocket', () => ({
  default: { on: vi.fn((type: string, handler: (data?: any) => void) => { handlers[type] = handler }) }
}))
vi.mock('@/utils/notificationSound', () => ({ playNotificationSound: vi.fn() }))

import request from '@/utils/request'
import { playNotificationSound } from '@/utils/notificationSound'
import { useChannelStore } from '@/stores/channel'

const notices: { title: string; body: string }[] = []
const originalNotification = window.Notification
let nextId = 100

beforeEach(() => {
  for (const key of Object.keys(handlers)) delete handlers[key]
  setActivePinia(createPinia())
  localStorage.clear()
  localStorage.setItem('userId', '1')
  localStorage.setItem('im:preferences:1', JSON.stringify({ message: true, sound: true, desktop: true }))
  vi.mocked(playNotificationSound).mockReset()
  notices.length = 0
  nextId = 100
  // setup.ts 里的 Notification 桩不可重配置，直接覆盖 writable 的值
  ;(window as any).Notification = Object.assign(
    class { constructor(title: string, options: NotificationOptions) { notices.push({ title, body: options.body || '' }) } },
    { permission: 'granted' })
})

afterEach(() => { (window as any).Notification = originalNotification })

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

  it('全局消息通知关闭时不提示，未读照常累计', async () => {
    localStorage.setItem('im:preferences:1', JSON.stringify({ message: false }))
    const store = await openChannels()

    broadcast(11)

    expect(notices).toEqual([])
    expect(playNotificationSound).not.toHaveBeenCalled()
    expect(store.totalBroadcastUnread).toBe(1)
  })
})

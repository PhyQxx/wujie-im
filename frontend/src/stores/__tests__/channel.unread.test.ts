import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

vi.mock('@/utils/request', () => ({ default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('@/utils/websocket', () => ({
  default: { on: vi.fn(), off: vi.fn(), send: vi.fn(), connect: vi.fn(), close: vi.fn() }
}))

import request from '@/utils/request'
import { useChannelStore } from '@/stores/channel'

beforeEach(() => {
  setActivePinia(createPinia())
  localStorage.setItem('userId', '1')
  localStorage.setItem('im:preferences:1', JSON.stringify({ message: false }))
  vi.mocked(request.get).mockReset()
})

describe('channel store unread', () => {
  it('汇总广播未读且讨论未读独立', async () => {
    vi.mocked(request.get).mockResolvedValue({ data: [
      { id: 1, name: 'A', conversationId: 11, unreadCount: 2, discussionUnread: 5 },
      { id: 2, name: 'B', conversationId: 12, unreadCount: 0, discussionUnread: 1 },
    ] } as any)
    const s = useChannelStore()
    await s.fetchChannels()
    expect(s.totalBroadcastUnread).toBe(2)
    expect(s.totalDiscussionUnread).toBe(6)
  })

  it('广播消息到达本地累加未读，清零后归零', async () => {
    vi.mocked(request.get).mockResolvedValue({ data: [
      { id: 1, name: 'A', conversationId: 11, unreadCount: 0, discussionUnread: 0 },
    ] } as any)
    const s = useChannelStore()
    await s.fetchChannels()
    s.onBroadcastMessage({ id: 100, conversationId: 11, stream: 'BROADCAST', content: 'hi', senderId: 9 } as any)
    expect(s.totalBroadcastUnread).toBe(1)
    s.clearUnread(1)
    expect(s.totalBroadcastUnread).toBe(0)
  })

  it('当前频道的讨论消息不计未读，其他频道计入', async () => {
    vi.mocked(request.get).mockResolvedValue({ data: [
      { id: 1, name: 'A', conversationId: 11, unreadCount: 0, discussionUnread: 0 },
      { id: 2, name: 'B', conversationId: 12, unreadCount: 0, discussionUnread: 0 },
    ] } as any)
    const s = useChannelStore()
    await s.fetchChannels()
    s.setCurrent(1)
    s.onDiscussionMessage({ id: 200, conversationId: 11, stream: 'DISCUSSION', content: 'yo', senderId: 9 } as any)
    expect(s.totalDiscussionUnread).toBe(0)
    s.onDiscussionMessage({ id: 201, conversationId: 12, stream: 'DISCUSSION', content: 'yo', senderId: 9 } as any)
    expect(s.totalDiscussionUnread).toBe(1)
  })

  it('历史定位或话题视图打开时，当前频道的讨论消息计未读', async () => {
    vi.mocked(request.get).mockResolvedValue({ data: [
      { id: 1, name: 'A', conversationId: 11, unreadCount: 0, discussionUnread: 0 },
    ] } as any)
    const s = useChannelStore()
    await s.fetchChannels()
    s.setCurrent(1)
    s.historyMessageId = '199'
    s.onDiscussionMessage({ id: 200, conversationId: 11, stream: 'DISCUSSION', content: 'yo', senderId: 9 } as any)
    expect(s.totalDiscussionUnread).toBe(1)
    s.historyMessageId = undefined
    s.topicMessageId = '201'
    s.onDiscussionMessage({ id: 202, conversationId: 11, stream: 'DISCUSSION', content: 'yo', senderId: 9 } as any)
    expect(s.totalDiscussionUnread).toBe(2)
  })

  it('广播抽屉开关状态可切换', async () => {
    vi.mocked(request.get).mockResolvedValue({ data: [] } as any)
    const s = useChannelStore()
    await s.fetchChannels()
    expect(s.broadcastDrawerOpen).toBe(false)
    s.openBroadcastDrawer()
    expect(s.broadcastDrawerOpen).toBe(true)
    s.closeBroadcastDrawer()
    expect(s.broadcastDrawerOpen).toBe(false)
  })

  it('reaction_update 与 message_edit 原位更新广播消息', async () => {
    vi.mocked(request.get).mockResolvedValue({ data: [
      { id: 1, name: 'A', conversationId: 11, unreadCount: 0, discussionUnread: 0 },
    ] } as any)
    const s = useChannelStore()
    await s.fetchChannels()
    s.onBroadcastMessage({ id: 100, conversationId: 11, stream: 'BROADCAST', content: 'hi', senderId: 9 } as any)
    s.onReactionUpdate({ channelId: 1, messageId: 100, reactions: [{ emoji: '👍', count: 1, userIds: [9] }] } as any)
    expect(s.broadcastMessages[1].find(m => m.id === 100)?.reactions?.[0].emoji).toBe('👍')
    s.onEdited({ channelId: 1, messageId: 100, content: 'edited!', editedAt: '2026-12-04T10:00:00' } as any)
    expect(s.broadcastMessages[1].find(m => m.id === 100)?.content).toBe('edited!')
    expect(s.broadcastMessages[1].find(m => m.id === 100)?.edited).toBe(1)
  })

  it('message_recalled 无 channelId 时兜底遍历全部频道 bucket 移除', async () => {
    vi.mocked(request.get).mockResolvedValue({ data: [
      { id: 1, name: 'A', conversationId: 11, unreadCount: 0, discussionUnread: 0 },
      { id: 2, name: 'B', conversationId: 12, unreadCount: 0, discussionUnread: 0 },
    ] } as any)
    const s = useChannelStore()
    await s.fetchChannels()
    s.onBroadcastMessage({ id: 100, conversationId: 11, stream: 'BROADCAST', content: 'hi', senderId: 1 } as any)
    s.onDiscussionMessage({ id: 200, conversationId: 12, stream: 'DISCUSSION', content: 'yo', senderId: 1 } as any)
    s.onRecalled({ messageId: 100 } as any)
    s.onRecalled({ messageId: 200 } as any)
    expect(s.broadcastMessages[1]).toHaveLength(0)
    expect(s.discussionMessages[2]).toHaveLength(0)
  })

  it('message_recalled 带 channelId 时仅移除对应频道的消息', async () => {
    vi.mocked(request.get).mockResolvedValue({ data: [
      { id: 1, name: 'A', conversationId: 11, unreadCount: 0, discussionUnread: 0 },
      { id: 2, name: 'B', conversationId: 12, unreadCount: 0, discussionUnread: 0 },
    ] } as any)
    const s = useChannelStore()
    await s.fetchChannels()
    s.onBroadcastMessage({ id: 100, conversationId: 11, stream: 'BROADCAST', content: 'a', senderId: 1 } as any)
    s.onBroadcastMessage({ id: 101, conversationId: 12, stream: 'BROADCAST', content: 'b', senderId: 1 } as any)
    s.onRecalled({ messageId: 100, channelId: 1 } as any)
    expect(s.broadcastMessages[1]).toHaveLength(0)
    expect(s.broadcastMessages[2]).toHaveLength(1)
  })

  it.each([
    { action: 'REMOVED', userId: 1 },
    { action: 'DISSOLVED', userId: 99 },
  ])('$action 立即移除当前频道并忽略过期列表请求', async ({ action, userId }) => {
    const response = { data: [{ id: 1, name: 'A', conversationId: 11, unreadCount: 0 }] } as any
    vi.mocked(request.get).mockResolvedValueOnce(response)
    const s = useChannelStore()
    await s.fetchChannels()
    s.setCurrent(1)
    s.onBroadcastMessage({ id: 100, conversationId: 11, senderId: 2 } as any)
    let resolveRefresh!: (value: typeof response) => void
    vi.mocked(request.get).mockReturnValueOnce(new Promise(resolve => { resolveRefresh = resolve }))
    const refresh = s.fetchChannels()

    s.onMemberUpdate({ channelId: 1, action, userId })
    expect(s.channels).toHaveLength(0)
    expect(s.currentChannelId).toBeNull()
    expect(s.broadcastMessages[1]).toBeUndefined()
    resolveRefresh(response)
    await refresh
    expect(s.channels).toHaveLength(0)
  })
})

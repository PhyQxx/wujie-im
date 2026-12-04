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

  it('当前频道讨论 Tab 的讨论消息不计未读，其他频道计入', async () => {
    vi.mocked(request.get).mockResolvedValue({ data: [
      { id: 1, name: 'A', conversationId: 11, unreadCount: 0, discussionUnread: 0 },
      { id: 2, name: 'B', conversationId: 12, unreadCount: 0, discussionUnread: 0 },
    ] } as any)
    const s = useChannelStore()
    await s.fetchChannels()
    s.setCurrent(1, 'discussion')
    s.onDiscussionMessage({ id: 200, conversationId: 11, stream: 'DISCUSSION', content: 'yo', senderId: 9 } as any)
    expect(s.totalDiscussionUnread).toBe(0)
    s.onDiscussionMessage({ id: 201, conversationId: 12, stream: 'DISCUSSION', content: 'yo', senderId: 9 } as any)
    expect(s.totalDiscussionUnread).toBe(1)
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
})

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

class FakeChannel {
  static instances: FakeChannel[] = []
  static sent: unknown[] = []
  onmessage: ((event: { data: unknown }) => void) | null = null
  constructor(public name: string) {
    FakeChannel.instances.push(this)
  }
  postMessage(data: unknown) {
    FakeChannel.sent.push(data)
  }
  close() {}
}

vi.mock('@/utils/websocket', () => ({ default: { on: vi.fn(), off: vi.fn() } }))
vi.mock('@/utils/request', () => ({ default: { get: vi.fn(), put: vi.fn(), post: vi.fn() } }))
vi.mock('element-plus', () => ({ ElMessage: vi.fn(), ElMessageBox: { confirm: vi.fn() } }))
vi.mock('@/utils/notificationSound', () => ({ playNotificationSound: vi.fn() }))
vi.mock('@/utils/personalChatState', () => ({
  conversationPreference: vi.fn(() => ({ muted: false })),
  messageWasDeleted: vi.fn(() => false),
  syncPersonalChatState: vi.fn(),
  discardDeletedSavedMessages: vi.fn()
}))
vi.mock('@/utils/desktop', () => ({ parseMessageMeta: vi.fn(() => ({})), desktopAvailable: { value: false } }))
vi.mock('@/api/announcement', () => ({
  announcementApi: { list: vi.fn(), unread: vi.fn(), markRead: vi.fn() }
}))

import request from '@/utils/request'
import { announcementApi } from '@/api/announcement'
import { useConversationStore } from '@/stores/conversation'
import { useMessageStore } from '@/stores/message'
import { useNotificationStore } from '@/stores/notification'
import { useAnnouncementStore } from '@/stores/announcement'

beforeEach(() => {
  vi.useFakeTimers()
  vi.stubGlobal('BroadcastChannel', FakeChannel)
  FakeChannel.instances = []
  FakeChannel.sent = []
  setActivePinia(createPinia())
  localStorage.setItem('userId', '1')
  vi.mocked(request.get).mockResolvedValue({ data: [] })
  vi.mocked(request.put).mockResolvedValue({ data: {} })
  vi.mocked(announcementApi.markRead).mockResolvedValue({} as any)
})

afterEach(() => {
  vi.advanceTimersByTime(250)
  vi.unstubAllGlobals()
  vi.useRealTimers()
})

async function flushBroadcast() {
  await Promise.resolve()
  vi.advanceTimersByTime(250)
}

describe('read actions broadcast cross-tab unread sync', () => {
  it('broadcasts when opening a conversation clears its unread', async () => {
    const conversations = useConversationStore()
    conversations.conversations = [{ id: 1, unreadCount: 2 } as any]
    conversations.setCurrentConversation(conversations.conversations[0])

    await flushBroadcast()
    expect(FakeChannel.sent).toHaveLength(1)
  })

  it('does not broadcast when opening without clearing unread', async () => {
    const conversations = useConversationStore()
    conversations.conversations = [{ id: 1, unreadCount: 2 } as any]
    conversations.setCurrentConversation(conversations.conversations[0], false)

    await flushBroadcast()
    expect(FakeChannel.sent).toHaveLength(0)
  })

  it('broadcasts after marking messages read', async () => {
    const conversations = useConversationStore()
    conversations.currentConversation = { id: 4 } as any
    const store = useMessageStore()

    await store.markAsRead(4, 12)
    await flushBroadcast()
    expect(FakeChannel.sent).toHaveLength(1)
  })

  it('broadcasts after marking a notification read', async () => {
    const store = useNotificationStore()
    await store.markRead(9)

    await flushBroadcast()
    expect(FakeChannel.sent).toHaveLength(1)
  })

  it('broadcasts after marking all notifications read', async () => {
    const store = useNotificationStore()
    await store.markAllRead()

    await flushBroadcast()
    expect(FakeChannel.sent).toHaveLength(1)
  })

  it('broadcasts after marking an announcement read', async () => {
    const store = useAnnouncementStore()
    await store.markRead(5)

    await flushBroadcast()
    expect(FakeChannel.sent).toHaveLength(1)
  })
})

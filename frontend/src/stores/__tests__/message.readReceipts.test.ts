import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

const wsHandlers: Record<string, (data?: any) => void> = {}
vi.mock('@/utils/websocket', () => ({
  default: { on: vi.fn((type: string, handler: (data?: any) => void) => { wsHandlers[type] = handler }) }
}))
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

import request from '@/utils/request'
import { useConversationStore } from '@/stores/conversation'
import { useMessageStore } from '@/stores/message'

vi.mocked(request.get).mockResolvedValue({ data: [] })

beforeEach(() => {
  for (const key of Object.keys(wsHandlers)) delete wsHandlers[key]
  setActivePinia(createPinia())
  localStorage.setItem('userId', '1')
})

describe('message store read receipts', () => {
  it('advances the reader watermark and marks my messages READ on message_read', () => {
    const conversations = useConversationStore()
    conversations.currentConversation = { id: 4, type: 'GROUP' } as any
    const store = useMessageStore()
    store.messages = [{ id: 12, conversationId: 4, senderId: 1, content: 'hi',
      contentType: 'TEXT', status: 'DELIVERED', createTime: '' } as any]
    store.readReceiptMembers = [{ userId: 2, nickname: '成员2', lastReadId: 10 }]

    store.initWsListener()
    wsHandlers.message_read({ conversationId: 4, messageId: 12, readBy: 2 })

    expect(store.messages[0].status).toBe('READ')
    expect(store.readReceiptMembers[0].lastReadId).toBe(12)
  })

  it('keeps the highest watermark when a reader reports an older cursor', () => {
    const conversations = useConversationStore()
    conversations.currentConversation = { id: 4, type: 'GROUP' } as any
    const store = useMessageStore()
    store.readReceiptMembers = [{ userId: 2, nickname: '成员2', lastReadId: 20 }]

    store.initWsListener()
    wsHandlers.message_read({ conversationId: 4, messageId: 12, readBy: 2 })

    expect(store.readReceiptMembers[0].lastReadId).toBe(20)
  })

  it('fetches group member watermarks for the current conversation', async () => {
    const conversations = useConversationStore()
    conversations.currentConversation = { id: 4, type: 'GROUP' } as any
    const store = useMessageStore()
    vi.mocked(request.get).mockResolvedValue({ data: [
      { userId: 1, nickname: '我', lastReadId: 13 },
      { userId: 2, nickname: '同事', lastReadId: 13 },
      { userId: 3, nickname: '小李', lastReadId: 10 }
    ] })

    await store.fetchReadReceipts(4)

    expect(request.get).toHaveBeenCalledWith('/message/read-receipts/4')
    expect(store.readReceiptMembers).toHaveLength(3)
  })

  it('discards a stale response after switching conversations', async () => {
    const conversations = useConversationStore()
    conversations.currentConversation = { id: 4, type: 'GROUP' } as any
    const store = useMessageStore()
    vi.mocked(request.get).mockImplementation(() => new Promise(resolve =>
      setTimeout(() => resolve({ data: [{ userId: 2, nickname: '旧会话成员', lastReadId: 9 }] }), 10)))

    const pending = store.fetchReadReceipts(4)
    conversations.currentConversation = { id: 5, type: 'GROUP' } as any
    await pending

    expect(store.readReceiptMembers).toEqual([])
  })
})

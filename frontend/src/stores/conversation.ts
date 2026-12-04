import { defineStore } from 'pinia'
import { ref } from 'vue'
import type { Conversation, ConversationVisibility } from '@/types'
import request from '@/utils/request'
import { notifyUnreadChanged } from '@/utils/crossTabUnread'
import { discardDeletedSavedMessages, syncPersonalChatState } from '@/utils/personalChatState'

export const useConversationStore = defineStore('conversation', () => {
  const conversations = ref<Conversation[]>([])
  const currentConversation = ref<Conversation | null>(null)
  const loading = ref(false)

  let fetchVersion = 0
  let pending: { account: string; promise: Promise<void> } | undefined
  function fetchConversations(force = false): Promise<void> {
    const userId = localStorage.getItem('userId')
    if (!userId) return Promise.resolve()
    if (!force && pending?.account === userId) return pending.promise
    const version = ++fetchVersion
    loading.value = true
    const promise = request.get(`/conversation/list/${userId}`, {
      params: { includeClosed: true }, accountId: userId
    }).then(res => {
      if (version !== fetchVersion || userId !== localStorage.getItem('userId')) return
      const rows: Conversation[] = res.data || []
      for (const row of rows) rememberCutoff(row)
      conversations.value = rows
      const current = currentConversation.value
      const updated = rows.find(row => row.id === current?.id)
      if (current && (!updated || updated.visibility === 'CLOSED' ||
          (updated.historyClearedThrough || 0) > (current.historyClearedThrough || 0))) {
        currentConversation.value = null
      }
    }).finally(() => {
      if (version === fetchVersion) { pending = undefined; loading.value = false }
    })
    pending = { account: userId, promise }
    return promise
  }

  function clearConversations() {
    fetchVersion++
    pending = undefined
    conversations.value = []
    currentConversation.value = null
    loading.value = false
  }

  function rememberCutoff(conversation: Pick<Conversation, 'id' | 'historyClearedThrough'>) {
    if (conversation.historyClearedThrough) discardDeletedSavedMessages(conversation.id, conversation.historyClearedThrough)
  }

  function upsertConversation(conversation: Conversation) {
    rememberCutoff(conversation)
    const existing = conversations.value.find(row => row.id === conversation.id)
    const updated = { ...existing, ...conversation }
    conversations.value = [updated, ...conversations.value.filter(row => row.id !== updated.id)]
    return updated
  }

  async function changeVisibility(conversation: Conversation, visibility: ConversationVisibility) {
    const accountId = localStorage.getItem('userId') || undefined
    const response = await request.put(`/conversation/${conversation.id}/visibility`, undefined, {
      params: { visibility }, accountId
    })
    const updated: Conversation = { ...conversation, ...response.data }
    if (accountId !== localStorage.getItem('userId')) return updated
    rememberCutoff(updated)
    if (updated.visibility === 'DELETED') {
      conversations.value = conversations.value.filter(row => row.id !== updated.id)
      void syncPersonalChatState()
    } else {
      upsertConversation(updated)
    }
    if (updated.visibility !== 'OPEN' && currentConversation.value?.id === updated.id) {
      currentConversation.value = null
    }
    void fetchConversations(true).catch(() => {})
    return updated
  }

  function setCurrentConversation(conv: Conversation, clearUnread = true) {
    currentConversation.value = conv
    // clear unread
    const idx = conversations.value.findIndex(c => c.id === conv.id)
    if (clearUnread && idx > -1) {
      conversations.value[idx].unreadCount = 0
      notifyUnreadChanged()
    }
  }

  async function createConversation(type: 'SINGLE' | 'GROUP', typeId: number) {
    const userId = localStorage.getItem('userId') || undefined
    await pending?.promise.catch(() => {})
    let res
    if (type === 'SINGLE') {
      res = await request.post('/conversation/single', { userId, otherUserId: typeId }, { accountId: userId })
    } else {
      res = await request.post('/conversation/group', { userId, groupId: typeId }, { accountId: userId })
    }
    return upsertConversation(res.data)
  }

  async function openSelf() {
    const accountId = localStorage.getItem('userId') || undefined
    await pending?.promise.catch(() => {})
    const response = await request.put('/desktop/self', undefined, { accountId })
    const conversation: Conversation = response.data
    return upsertConversation(conversation)
  }

  function updateLastMessage(conversationId: number, content: string, time: string) {
    const idx = conversations.value.findIndex(c => c.id === conversationId)
    if (idx > -1) {
      conversations.value[idx].lastMessageContent = content
      conversations.value[idx].lastMessageTime = time
      // move to front
      const conv = conversations.value.splice(idx, 1)[0]
      conversations.value.unshift(conv)
    }
  }

  return { conversations, currentConversation, loading, fetchConversations, clearConversations, setCurrentConversation,
    createConversation, openSelf, updateLastMessage, changeVisibility, rememberCutoff }
})

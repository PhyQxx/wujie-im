import { defineStore } from 'pinia'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ref, nextTick, watch } from 'vue'
import { conversationPreference, messageWasDeleted, syncPersonalChatState } from '@/utils/personalChatState'
import { readUserPreferences, writeUserPreferences } from '@/utils/userPreferences'
import { playNotificationSound } from '@/utils/notificationSound'
import type { Message } from '@/types'
import type { ReadReceiptMember } from '@/utils/readReceipts'
import request from '@/utils/request'
import { parseMessageMeta, desktopAvailable } from '@/utils/desktop'
import { messageApi } from '@/api/message'
import wsClient from '@/utils/websocket'
import { notifyUnreadChanged } from '@/utils/crossTabUnread'
import { useConversationStore } from './conversation'
import { useChannelStore } from './channel'

export const useMessageStore = defineStore('message', () => {
  const conversationStore = useConversationStore()
  const messages = ref<Message[]>([])
  const loading = ref(false)
  const viewingHistory = ref(false)
  const loadingMore = ref(false)
  const hasMore = ref(true)
  const lastReadId = ref<number>(0)
  const readReceiptMembers = ref<ReadReceiptMember[]>([])
  const isRobotTyping = ref(false)

  let listenersInitialized = false
  function initWsListener() {
    if (listenersInitialized) return
    listenersInitialized = true
    wsClient.on('auth', async (data: any) => {
      if (data?.code !== 200) return
      const conversations = useConversationStore()
      try {
        const preferences = await request.get('/user/preferences')
        writeUserPreferences(preferences.data)
        await conversations.fetchConversations()
        const id = conversations.currentConversation?.id
        if (id) await fetchMessages(id)
      } catch { /* request layer displays errors; retry on next connection */ }
    })
    wsClient.on('ai_credit_required', () => {
      void ElMessageBox.confirm('AI 额度已用完，可以签到或完成任务获取额度。', 'AI 额度', {
        confirmButtonText: '查看额度', cancelButtonText: '关闭'
      }).then(async () => {
        const { default: router } = await import('@/router')
        await router.push({ name: 'Settings', query: { section: 'ai-credits' } })
      }).catch(() => {})
    })
    wsClient.on('ai_delta', (data: any) => {
      if (Number(useConversationStore().currentConversation?.id) !== Number(data.conversationId)) return
      isRobotTyping.value = false
      const existing = messages.value.find(item => String(item.id) === data.streamId)
      if (existing) existing.content += data.content
      else messages.value.push({ id: data.streamId, conversationId: data.conversationId,
        senderId: data.senderId, senderName: data.senderName, content: data.content, contentType: 'AI',
        status: 'SENDING', createTime: new Date().toISOString(), meta: JSON.stringify({ clientMsgId: data.streamId }) } as any)
    })
    wsClient.on('conversation_visibility_changed', (data?: { conversationId: number; historyClearedThrough: number }) => {
      if (data?.conversationId) {
        conversationStore.rememberCutoff({ id: Number(data.conversationId), historyClearedThrough: Number(data.historyClearedThrough) })
      }
      void conversationStore.fetchConversations(true).catch(() => {})
      void syncPersonalChatState()
    })
    wsClient.on('message', (msg: any) => {
      if (!msg || !msg.conversationId) return
      // 频道广播/讨论流由 channelStore 接管，不进普通会话流
      if (msg.stream === 'BROADCAST' || msg.stream === 'DISCUSSION') {
        const channel = useChannelStore().channels.find(row => Number(row.conversationId) === Number(msg.conversationId))
        if (msg.stream === 'BROADCAST' && msg.contentType !== 'SYSTEM' && channel && !channel.muted
            && Number(msg.senderId) !== Number(localStorage.getItem('userId'))) sendBrowserNotification(msg)
        return
      }
      if (messageWasDeleted(Number(msg.conversationId), Number(msg.id))) return

      const conversationStore = useConversationStore()
      const currentUserId = Number(localStorage.getItem('userId'))
      const currentConvId = conversationStore.currentConversation?.id

      // 如果收到的是机器人的消息，停止打字动画
      if (msg.contentType === 'AI') {
        isRobotTyping.value = false
      }

      // 1. 始终更新会话列表预览
      const exists = conversationStore.conversations.some(c => String(c.id) === String(msg.conversationId))
      if (!exists) void conversationStore.fetchConversations().catch(() => {})
      conversationStore.updateLastMessage(Number(msg.conversationId), msg.content, msg.createTime)

      // 2. 如果是当前会话
      if (currentConvId && Number(currentConvId) === Number(msg.conversationId)) {
        // 解析 meta 检查 clientMsgId (用于去重)
        let clientMsgId: string | null = null
        if (msg.meta) {
          try {
            const metaObj = typeof msg.meta === 'string' ? JSON.parse(msg.meta) : msg.meta
            clientMsgId = metaObj.clientMsgId
          } catch {}
        }

        const idx = messages.value.findIndex(m => {
          // 匹配真实 ID
          if (Number(m.id) === Number(msg.id)) return true
          // 匹配客户端临时 ID (处理自己发送的消息回显)
          if (clientMsgId && m.status === 'SENDING') {
            return String(m.id) === String(clientMsgId)
          }
          return false
        })

        if (idx > -1) {
          // 找到已存在的消息（可能是临时消息或是 POST 先返回了），更新状态
          messages.value[idx] = { ...msg, status: 'DELIVERED' }
        } else {
          // 新消息
          messages.value.push(msg)
          
          const viewport = document.querySelector('.messages')
          const visibleAtBottom = !document.hidden && !viewingHistory.value && viewport && viewport.scrollHeight - viewport.scrollTop - viewport.clientHeight < 140
          if (Number(msg.senderId) !== Number(currentUserId) && visibleAtBottom) {
            void markAsRead(Number(msg.conversationId), Number(msg.id)).catch(() => {})
          }
          
          nextTick(() => {
            const el = document.querySelector('.messages')
            if (el && !viewingHistory.value && el.scrollHeight - el.scrollTop - el.clientHeight < 140) el.scrollTop = el.scrollHeight
          })
        }
      } else {
        // 3. 非当前会话，且不是自己发的，增加未读计数并发送通知
        if (Number(msg.senderId) !== Number(currentUserId)) {
          const conv = conversationStore.conversations.find(c => Number(c.id) === Number(msg.conversationId))
          if (conv) {
            conv.unreadCount = (conv.unreadCount || 0) + 1
          }
          sendBrowserNotification(msg)
        }
      }
    })

    wsClient.on('message_read', (data: any) => {
      const current = useConversationStore().currentConversation
      if (!current || Number(current.id) !== Number(data.conversationId)) return
      const member = readReceiptMembers.value.find(m => Number(m.userId) === Number(data.readBy))
      if (member) member.lastReadId = Math.max(Number(member.lastReadId) || 0, Number(data.messageId))
      messages.value.forEach(m => {
        if (m.senderId !== data.readBy && m.id <= data.messageId) {
          m.status = 'READ'
        }
      })
    })

    wsClient.on('message_recalled', (data: any) => {
      const messageId = typeof data === 'number' ? data : data?.messageId
      if (messageId) {
        const msg = messages.value.find(m => m.id === messageId)
        if (msg) { 
          msg.recall = true
          msg.content = '消息已撤回' 
          msg.status = 'RECALLED'
        }
      }
    })

    wsClient.on('mention', (data: any) => {
      if (conversationPreference(Number(data.conversationId)).muted || !readUserPreferences().message) return
      ElMessage({
        message: `${data.senderName} 在${data.channelId ? '频道讨论' : '群聊'}中 @ 了你`,
        type: 'warning',
        duration: 5000,
        showClose: true
      })
    })
  }

  function sendBrowserNotification(msg: any) {
    if (conversationPreference(Number(msg.conversationId)).muted) return
    const preferences = readUserPreferences()
    if (!preferences.message) return
    if (preferences.sound) void playNotificationSound()
    if (preferences.desktop && 'Notification' in window && Notification.permission === 'granted') {
      const senderName = msg.senderName || '新消息'
      const content = msg.content || ''
      new Notification(senderName, {
        body: content.length > 50 ? content.substring(0, 50) + '...' : content,
        icon: '/favicon.ico',
        tag: msg.id?.toString()
      })
    }
  }

  let fetchVersion = 0
  async function fetchMessages(conversationId: number, beforeId?: number) {
    const version = ++fetchVersion
    const isLoadMore = !!beforeId
    loadingMore.value = isLoadMore
    loading.value = !isLoadMore
    if (!isLoadMore) hasMore.value = true
    try {
      const res = await request.get('/conversation/' + conversationId + '/messages', {
        params: beforeId ? { beforeId } : {}
      })
      if (version !== fetchVersion || conversationStore.currentConversation?.id !== conversationId) return false
      const newMessages: Message[] = res.data || []
      if (isLoadMore) {
        messages.value.unshift(...newMessages)
        if (newMessages.length < 50) {
          hasMore.value = false
        }
      } else {
        messages.value = newMessages
        viewingHistory.value = false
        if (conversationStore.currentConversation?.type === 'GROUP') void fetchReadReceipts(conversationId)
      }
      return true
    } finally {
      if (version === fetchVersion) {
        loading.value = false
        loadingMore.value = false
      }
    }
  }

  async function sendMessage(params: { conversationId: number; content: string; contentType: string; meta?: string; replyId?: number;
    attachmentIds?: string[]; stickerItemId?: number; clientMsgId?: string; signal?: AbortSignal }) {
    const currentUserId = Number(localStorage.getItem('userId'))
    const tempId = params.clientMsgId || crypto.randomUUID?.() || `${Date.now()}-${Array.from(crypto.getRandomValues(new Uint32Array(4))).join('-')}`
    
    // 自动开启机器人打字提示
    const conversationStore = useConversationStore()
    const conv = conversationStore.conversations.find(c => Number(c.id) === Number(params.conversationId))
    if (params.contentType !== 'STICKER' && conv?.type === 'SINGLE' && conv.targetUser?.role === 'ROBOT') {
      isRobotTyping.value = true
    }

    // 将 tempId 放入 meta 以便去重
    const metaObj = params.meta ? JSON.parse(params.meta) : {}
    metaObj.clientMsgId = tempId
    if (params.stickerItemId) metaObj.stickerItemId = params.stickerItemId
    const finalMeta = JSON.stringify(metaObj)

    const tempMsg: Message = {
      id: tempId as any,
      conversationId: params.conversationId,
      senderId: currentUserId,
      content: params.content,
      contentType: params.contentType as any,
      meta: finalMeta,
      replyId: params.replyId,
      status: 'SENDING',
      createTime: new Date().toISOString()
    }
    if (!params.attachmentIds?.length && conversationStore.currentConversation?.id === params.conversationId) messages.value.push(tempMsg)

    try {
      const { signal, clientMsgId: _clientMsgId, ...body } = params
      const res = await request.post('/message/send', {
        ...body,
        meta: finalMeta,
        senderId: currentUserId
      }, { signal, accountId: String(currentUserId) })
      if (messageWasDeleted(params.conversationId, Number(res.data.id))) return res.data
      
      const idx = messages.value.findIndex(m => String(m.id) === tempId)
      if (idx > -1) {
        messages.value[idx] = { ...res.data, status: 'DELIVERED' }
      } else if (params.attachmentIds?.length && conversationStore.currentConversation?.id === params.conversationId
          && !messages.value.some(message => String(message.id) === String(res.data.id))) {
        messages.value.push({ ...res.data, status: 'DELIVERED' })
      }
      return res.data
    } catch (e: any) {
      const idx = messages.value.findIndex(m => String(m.id) === tempId)
      if (idx > -1) messages.value[idx].status = 'FAILED'
      isRobotTyping.value = false // 发送失败则关闭机器人打字提示
      throw e
    }
  }

  async function fetchReadReceipts(conversationId: number) {
    const conv = conversationStore.currentConversation
    if (!conv || Number(conv.id) !== conversationId || conv.type !== 'GROUP') return
    try {
      const res = await request.get(`/message/read-receipts/${conversationId}`)
      if (Number(conversationStore.currentConversation?.id) !== conversationId) return
      readReceiptMembers.value = res.data || []
    } catch { /* 回执加载失败不影响消息展示 */ }
  }

  async function focusMessage(conversationId: number, messageId: string | number) {
    const version = ++fetchVersion
    loading.value = false
    loadingMore.value = false
    const response = desktopAvailable.value
      ? await request.get(`/desktop/context/${conversationId}/${messageId}`)
      : await request.get(`/conversation/${conversationId}/messages`, { params: { beforeId: Number(messageId) + 1, limit: 50 } })
    if (version !== fetchVersion || Number(useConversationStore().currentConversation?.id) !== conversationId) return
    viewingHistory.value = true
    messages.value = desktopAvailable.value ? response.data.messages : response.data || []
    void fetchReadReceipts(conversationId)
    hasMore.value = desktopAvailable.value ? response.data.hasOlder : messages.value.length === 50
    await nextTick()
    const anchor = document.getElementById(`msg-${messageId}`)
    anchor?.scrollIntoView({ block: 'center' })
    anchor?.classList.add('jump-highlight')
    setTimeout(() => anchor?.classList.remove('jump-highlight'), 2000)
  }

  async function retryMessage(message: Message) {
    if (message.status !== 'FAILED') return
    message.status = 'SENDING'
    try {
      const response = await request.post('/message/send', {
        conversationId: message.conversationId, content: message.content,
        contentType: message.contentType, meta: message.meta, replyId: message.replyId,
        stickerItemId: message.contentType === 'STICKER' ? Number(parseMessageMeta(message.meta).stickerItemId) : undefined
      })
      const index = messages.value.findIndex(item => item === message || item.id === message.id)
      if (index >= 0) messages.value[index] = { ...response.data, status: 'DELIVERED' }
    } catch { message.status = 'FAILED' }
  }

  async function recallMessage(messageId: number) {
    const userId = Number(localStorage.getItem('userId'))
    await messageApi.recall(messageId, userId)
    const msg = messages.value.find(m => m.id === messageId)
    if (msg) { 
      msg.recall = true
      msg.content = '消息已撤回'
      msg.status = 'RECALLED' 
    }
  }

  async function markAsRead(conversationId: number, messageId: number) {
    const accountId = localStorage.getItem('userId')
    if (!accountId || conversationStore.currentConversation?.id !== conversationId ||
        !Number.isSafeInteger(messageId) || messageId <= 0) return
    await request.put('/message/read', { conversationId, messageId }, { accountId })
    notifyUnreadChanged()
  }

  function clear() {
    fetchVersion++
    messages.value = []
    readReceiptMembers.value = []
    loading.value = false
    loadingMore.value = false
    viewingHistory.value = false
    isRobotTyping.value = false
    lastReadId.value = 0
    hasMore.value = true
  }

  watch(() => conversationStore.currentConversation?.id, clear, { flush: 'sync' })

  return {
    messages, loading, viewingHistory, loadingMore, hasMore, lastReadId, readReceiptMembers, isRobotTyping,
    initWsListener, fetchMessages, fetchReadReceipts, focusMessage, sendMessage, retryMessage, recallMessage, markAsRead, clear
  }
})

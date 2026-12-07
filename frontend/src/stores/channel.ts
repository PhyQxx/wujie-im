import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import request from '@/utils/request'
import wsClient from '@/utils/websocket'
import { notifyUnreadChanged } from '@/utils/crossTabUnread'
import { sendBrowserNotification } from '@/utils/browserNotification'
import { withUserPreferencesReady } from '@/utils/userPreferences'
import type { ChannelMember, ChannelSummary, Message } from '@/types'

export const useChannelStore = defineStore('channel', () => {
  const channels = ref<ChannelSummary[]>([])
  const currentChannelId = ref<number | null>(null)
  const broadcastDrawerOpen = ref(false)
  const historyMessageId = ref<string>()
  const topicMessageId = ref<string>()
  const members = ref<ChannelMember[]>([])
  const broadcastMessages = ref<Record<number, Message[]>>({})
  const discussionMessages = ref<Record<number, Message[]>>({})
  const loading = ref(false)

  let listenersInitialized = false
  let fetchVersion = 0
  let channelsAccount: string | null = null

  const currentChannel = computed(() =>
    channels.value.find(c => c.id === currentChannelId.value) || null)
  const totalBroadcastUnread = computed(() =>
    channels.value.reduce((sum, c) => sum + (c.unreadCount || 0), 0))
  const totalDiscussionUnread = computed(() =>
    channels.value.reduce((sum, c) => sum + (c.discussionUnread || 0), 0))

  function initWsListener() {
    if (listenersInitialized) return
    listenersInitialized = true
    wsClient.on('message', (msg: any) => {
      if (msg?.stream === 'BROADCAST') onBroadcastMessage(msg)
      else if (msg?.stream === 'DISCUSSION') onDiscussionMessage(msg)
    })
    wsClient.on('message_edit', (data: any) => onEdited(data))
    wsClient.on('reaction_update', (data: any) => onReactionUpdate(data))
    wsClient.on('message_recalled', (data: any) => onRecalled(data))
    wsClient.on('channel_update', (data: any) => onChannelUpdate(data))
    wsClient.on('channel_pin_update', (data: { channelId: number; pinnedMessageId?: number }) => {
      onChannelUpdate({ channelId: data.channelId, pinnedMessageId: data.pinnedMessageId ?? null })
    })
    wsClient.on('channel_member_update', (data: any) => onMemberUpdate(data))
    wsClient.on('channel_moderation_update', onModerationUpdate)
    wsClient.on('error', refreshAfterGovernanceError)
  }

  async function fetchChannels() {
    const version = ++fetchVersion
    const account = localStorage.getItem('userId')
    loading.value = true
    try {
      const res = await request.get('/channel/list')
      if (version === fetchVersion && account === localStorage.getItem('userId')) {
        const rows = (res.data || []) as ChannelSummary[]
        const visibleIds = new Set(rows.map(row => row.id))
        for (const row of channels.value) if (!visibleIds.has(row.id)) clearMessages(row.id)
        if (currentChannelId.value !== null && !visibleIds.has(currentChannelId.value)) {
          currentChannelId.value = null
          members.value = []
        }
        channelsAccount = account
        channels.value = rows
      }
    } finally {
      if (version === fetchVersion) loading.value = false
    }
  }

  async function searchSquare(keyword?: string, category?: string, cursor?: string) {
    const res = await request.get('/channel/directory', { params: { keyword, category, cursor }, silent: true })
    return res.data
  }

  async function joinChannel(channelId: number, reason?: string) {
    const res = await request.post(`/channel/${channelId}/join`, { reason: reason || '' })
    await fetchChannels()
    return res.data
  }

  async function joinByInviteCode(code: string) {
    const res = await request.post(`/channel/join/invite/${encodeURIComponent(code)}`, {}, { silent: true })
    return res.data as string
  }

  async function fetchInviteInfo(code: string) {
    const res = await request.get(`/channel/invite/${encodeURIComponent(code)}/preview`, { silent: true })
    return res.data
  }

  async function createChannel(payload: { name: string; description?: string; avatar?: string;
    type: 'PUBLIC' | 'PRIVATE'; needAudit?: number; category?: string }) {
    const res = await request.post('/channel', payload)
    await fetchChannels()
    return res.data
  }

  async function fetchMembers(channelId: number) {
    const res = await request.get(`/channel/${channelId}/members`)
    const rows = res.data || []
    if (currentChannelId.value === channelId) members.value = rows
    return rows
  }

  async function updateChannel(channelId: number, payload: { name?: string; description?: string;
    avatar?: string; type?: string; needAudit?: number; category?: string }) {
    await request.put(`/channel/${channelId}`, payload)
    await fetchChannels()
  }

  async function updateAnnouncement(channelId: number, announcement: string) {
    await request.put(`/channel/${channelId}/announcement`, { announcement })
    const ch = channels.value.find(c => c.id === channelId)
    if (ch) ch.announcement = announcement
  }

  async function updateChannelAvatar(channelId: number, avatar: string) {
    const accountId = localStorage.getItem('userId') ?? undefined
    await request.put(`/channel/${channelId}`, { avatar }, { accountId })
    if (accountId === localStorage.getItem('userId')) onChannelUpdate({ channelId, avatar })
  }

  async function updatePreferences(channelId: number, patch: { pinned?: boolean; muted?: boolean }) {
    await request.patch(`/channel/${channelId}/preferences`, patch)
    onChannelUpdate({ channelId, ...patch })
  }

  async function pinBroadcast(channelId: number, messageId: number | null) {
    await request.put(`/channel/${channelId}/pin`, { messageId })
  }

  async function leaveChannel(channelId: number) {
    await request.post(`/channel/${channelId}/leave`, {})
    forgetChannel(channelId)
  }

  async function removeMember(channelId: number, userId: number) {
    await request.delete(`/channel/${channelId}/member/${userId}`)
    await fetchMembers(channelId)
    await refreshMemberCount(channelId)
  }

  async function setAdmin(channelId: number, userId: number, isAdmin: boolean) {
    await request.post(`/channel/${channelId}/admin`, { userId, isAdmin })
    await fetchMembers(channelId)
  }

  async function transferOwnership(channelId: number, newOwnerId: number) {
    await request.post(`/channel/${channelId}/transfer`, { newOwnerId })
    await fetchChannels()
    await fetchMembers(channelId)
  }

  async function dissolveChannel(channelId: number) {
    await request.delete(`/channel/${channelId}`)
    forgetChannel(channelId)
  }

  function forgetChannel(channelId: number) {
    fetchVersion++
    loading.value = false
    channels.value = channels.value.filter(c => c.id !== channelId)
    clearMessages(channelId)
    if (currentChannelId.value === channelId) {
      currentChannelId.value = null
      historyMessageId.value = undefined
      topicMessageId.value = undefined
      members.value = []
    }
  }

  async function addRobot(channelId: number, robotId: number) {
    await request.post(`/channel/${channelId}/robot`, { robotId })
    await fetchMembers(channelId)
  }

  async function fetchJoinRequests(channelId: number) {
    const res = await request.get(`/channel/${channelId}/joinRequests`)
    return res.data || []
  }

  async function handleJoinRequest(requestId: number, action: 'agree' | 'reject') {
    await request.post(`/channel/joinRequest/${requestId}/handle`, null, { params: { action: action.toUpperCase() } })
  }

  function setCurrent(channelId: number) {
    if (currentChannelId.value !== channelId) members.value = []
    currentChannelId.value = channelId
  }

  function openBroadcastDrawer() {
    broadcastDrawerOpen.value = true
  }

  function closeBroadcastDrawer() {
    broadcastDrawerOpen.value = false
  }

  function appendTo(bucket: Record<number, Message[]>, channelId: number, msg: Message) {
    const list = bucket[channelId] || (bucket[channelId] = [])
    if (list.some(m => Number(m.id) === Number(msg.id))) return false
    list.push(msg)
    list.sort((a, b) => Number(a.id) - Number(b.id))
    return true
  }

  function onBroadcastMessage(msg: any) {
    const account = localStorage.getItem('userId')
    if (account !== channelsAccount) return
    const ch = channels.value.find(c => Number(c.conversationId) === Number(msg.conversationId))
    if (!ch) return
    const added = appendTo(broadcastMessages.value, ch.id, msg as Message)
    if (added && Number(msg.senderId) !== Number(account)) {
      ch.unreadCount = (ch.unreadCount || 0) + 1
      // 提示挂在频道监听上：频道页不经过消息页，不能依赖消息 store 的监听
      if (msg.contentType !== 'SYSTEM' && !ch.muted) {
        withUserPreferencesReady(() => {
          const current = channels.value.find(row => row.id === ch.id)
          if (current && !current.muted && broadcastMessages.value[ch.id]?.includes(msg)) {
            sendBrowserNotification(msg)
          }
        })
      }
    }
  }

  function onDiscussionMessage(msg: any) {
    const ch = channels.value.find(c => Number(c.conversationId) === Number(msg.conversationId))
    if (!ch) return
    const isMine = Number(msg.senderId) === Number(localStorage.getItem('userId'))
    const isActive = ch.id === currentChannelId.value && !historyMessageId.value && !topicMessageId.value
    const cacheMessage = ch.id === currentChannelId.value || isMine || discussionMessages.value[ch.id]
    const added = !cacheMessage || appendTo(discussionMessages.value, ch.id, msg as Message)
    if (added && !isMine && !isActive) ch.discussionUnread = (ch.discussionUnread || 0) + 1
  }

  function onEdited(data: any) {
    const msg = broadcastMessages.value[data.channelId]?.find(m => Number(m.id) === Number(data.messageId))
    if (msg) {
      msg.content = data.content
      msg.edited = 1
      msg.editedAt = data.editedAt
    }
  }

  function onReactionUpdate(data: any) {
    for (const bucket of [broadcastMessages.value, discussionMessages.value]) {
      const msg = bucket[data.channelId]?.find(m => Number(m.id) === Number(data.messageId))
      if (msg) msg.reactions = data.reactions
    }
  }

  function onRecalled(data: any) {
    // 带 channelId 时按频道精确移除；旧推送/兜底场景（无 channelId）遍历全部频道 bucket
    const ch = data.channelId ? channels.value.find(c => Number(c.id) === Number(data.channelId)) : null
    const targetIds = ch ? [ch.id] : Object.keys({ ...broadcastMessages.value, ...discussionMessages.value }).map(Number)
    for (const id of targetIds) {
      for (const bucket of [broadcastMessages.value, discussionMessages.value]) {
        const list = bucket[id]
        if (list) bucket[id] = list.filter(m => Number(m.id) !== Number(data.messageId))
      }
    }
  }

  function onChannelUpdate(data: any) {
    const ch = channels.value.find(c => c.id === Number(data.channelId))
    if (!ch) return
    const { channelId: _c, ...patch } = data
    Object.assign(ch, patch)
  }

  async function refreshMemberCount(channelId: number) {
    const res = await request.get(`/channel/${channelId}`)
    const ch = channels.value.find(c => c.id === channelId)
    if (ch && res.data?.memberCount != null) ch.memberCount = res.data.memberCount
  }

  function onMemberUpdate(data: any) {
    const channelId = Number(data.channelId)
    const isTarget = Number(data.userId ?? data.targetUserId) === Number(localStorage.getItem('userId'))
    if (data.action === 'DISSOLVED' || (isTarget && ['REMOVED', 'LEAVE'].includes(data.action))) {
      forgetChannel(channelId)
      notifyUnreadChanged()
      return
    }
    const ch = channels.value.find(c => c.id === channelId)
    if (ch && data.memberCount != null) ch.memberCount = data.memberCount
    if (isTarget || data.action === 'TRANSFERRED') void fetchChannels().catch(() => {})
    if (currentChannelId.value === channelId) void fetchMembers(channelId).catch(() => {})
  }

  function onModerationUpdate(data: { channelId: string; status: ChannelSummary['status']; version: string }) {
    const id = Number(data?.channelId)
    const version = data?.version
    if (!id || typeof version !== 'string' || !/^\d+$/.test(version)) return
    if (data.status === 'DISSOLVED') {
      forgetChannel(id)
      return
    }
    if (data.status !== 'ACTIVE' && data.status !== 'SUSPENDED') return
    const channel = channels.value.find(row => row.id === id)
    if (channel) {
      const old = channel.moderationVersion || '0'
      if (version.length < old.length || (version.length === old.length && version <= old)) return
      channel.status = data.status
      channel.moderationVersion = version
    }
    void fetchChannels().catch(() => {})
  }

  function refreshAfterGovernanceError(error: { reason?: string; data?: { reason?: string } } | undefined) {
    const reason = error?.data?.reason || error?.reason
    if (reason === 'CHANNEL_SUSPENDED' || reason === 'CHANNEL_UNAVAILABLE') {
      void fetchChannels().catch(() => {})
    }
  }

  function clearUnread(channelId: number) {
    const ch = channels.value.find(c => c.id === channelId)
    if (ch?.unreadCount) {
      ch.unreadCount = 0
      notifyUnreadChanged()
    }
  }

  function clearDiscussionUnread(channelId: number) {
    const ch = channels.value.find(c => c.id === channelId)
    if (ch) ch.discussionUnread = 0
  }

  function clearMessages(channelId: number) {
    delete broadcastMessages.value[channelId]
    delete discussionMessages.value[channelId]
  }

  async function toggleReaction(messageId: number, emoji: string) {
    const res = await request.post(`/message/${messageId}/reaction`, { emoji })
    return res.data
  }

  async function editBroadcastMessage(messageId: number, content: string) {
    const res = await request.put(`/message/${messageId}/edit`, { content })
    return res.data
  }

  return {
    channels, currentChannelId, broadcastDrawerOpen, historyMessageId, topicMessageId, members, broadcastMessages, discussionMessages, loading,
    currentChannel, totalBroadcastUnread, totalDiscussionUnread,
    initWsListener, fetchChannels, searchSquare, joinChannel, joinByInviteCode, fetchInviteInfo, createChannel, updatePreferences, pinBroadcast,
    fetchMembers, updateChannel, updateChannelAvatar, updateAnnouncement, leaveChannel, removeMember, setAdmin, transferOwnership,
    dissolveChannel, addRobot, fetchJoinRequests, handleJoinRequest,
    setCurrent, openBroadcastDrawer, closeBroadcastDrawer, onBroadcastMessage, onDiscussionMessage, onEdited, onReactionUpdate, onRecalled, onChannelUpdate,
    onMemberUpdate, onModerationUpdate, refreshAfterGovernanceError, clearUnread, clearDiscussionUnread, clearMessages, toggleReaction, editBroadcastMessage,
    refreshMemberCount
  }
})

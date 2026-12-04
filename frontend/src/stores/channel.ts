import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import request from '@/utils/request'
import wsClient from '@/utils/websocket'
import type { ChannelMember, ChannelSummary, Message } from '@/types'

export type ChannelTab = 'broadcast' | 'discussion'

export const useChannelStore = defineStore('channel', () => {
  const channels = ref<ChannelSummary[]>([])
  const currentChannelId = ref<number | null>(null)
  const activeTab = ref<ChannelTab>('broadcast')
  const members = ref<ChannelMember[]>([])
  const broadcastMessages = ref<Record<number, Message[]>>({})
  const discussionMessages = ref<Record<number, Message[]>>({})
  const loading = ref(false)

  let listenersInitialized = false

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
    wsClient.on('channel_member_update', (data: any) => onMemberUpdate(data))
  }

  async function fetchChannels() {
    loading.value = true
    try {
      const res = await request.get('/channel/list')
      channels.value = res.data || []
    } finally {
      loading.value = false
    }
  }

  async function searchSquare(keyword?: string) {
    const res = await request.get('/channel/square', { params: keyword ? { keyword } : {} })
    return res.data || []
  }

  async function joinChannel(channelId: number, reason?: string) {
    const res = await request.post(`/channel/${channelId}/join`, { reason: reason || '' })
    await fetchChannels()
    return res.data
  }

  async function joinByInviteCode(code: string) {
    await request.post(`/channel/join/invite/${code}`, {})
    await fetchChannels()
  }

  async function fetchInviteInfo(code: string) {
    const res = await request.get(`/channel/invite/${code}`)
    return res.data
  }

  async function createChannel(payload: { name: string; description?: string; avatar?: string;
    type: 'PUBLIC' | 'PRIVATE'; needAudit?: number }) {
    const res = await request.post('/channel', payload)
    await fetchChannels()
    return res.data
  }

  async function fetchMembers(channelId: number) {
    const res = await request.get(`/channel/${channelId}/members`)
    members.value = res.data || []
    return members.value
  }

  async function updateChannel(channelId: number, payload: { name?: string; description?: string;
    avatar?: string; type?: string; needAudit?: number }) {
    await request.put(`/channel/${channelId}`, payload)
    await fetchChannels()
  }

  async function updateAnnouncement(channelId: number, announcement: string) {
    await request.put(`/channel/${channelId}/announcement`, { announcement })
    const ch = channels.value.find(c => c.id === channelId)
    if (ch) ch.announcement = announcement
  }

  async function leaveChannel(channelId: number) {
    await request.post(`/channel/${channelId}/leave`, {})
    channels.value = channels.value.filter(c => c.id !== channelId)
    if (currentChannelId.value === channelId) currentChannelId.value = null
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
    channels.value = channels.value.filter(c => c.id !== channelId)
    if (currentChannelId.value === channelId) currentChannelId.value = null
  }

  async function regenerateInviteCode(channelId: number) {
    const res = await request.post(`/channel/${channelId}/invite/regenerate`, {})
    await fetchChannels()
    return res.data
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

  function setCurrent(channelId: number, tab?: ChannelTab) {
    currentChannelId.value = channelId
    if (tab) activeTab.value = tab
  }

  function appendTo(bucket: Record<number, Message[]>, channelId: number, msg: Message) {
    const list = bucket[channelId] || (bucket[channelId] = [])
    if (!list.some(m => Number(m.id) === Number(msg.id))) {
      list.push(msg)
      list.sort((a, b) => Number(a.id) - Number(b.id))
    }
  }

  function onBroadcastMessage(msg: any) {
    const ch = channels.value.find(c => Number(c.conversationId) === Number(msg.conversationId))
    if (!ch) return
    appendTo(broadcastMessages.value, ch.id, msg as Message)
    if (Number(msg.senderId) !== Number(localStorage.getItem('userId'))) {
      ch.unreadCount = (ch.unreadCount || 0) + 1
    }
  }

  function onDiscussionMessage(msg: any) {
    const ch = channels.value.find(c => Number(c.conversationId) === Number(msg.conversationId))
    if (!ch) return
    const isMine = Number(msg.senderId) === Number(localStorage.getItem('userId'))
    const isActive = ch.id === currentChannelId.value && activeTab.value === 'discussion'
    if (isActive || isMine) appendTo(discussionMessages.value, ch.id, msg as Message)
    if (!isMine && !isActive) ch.discussionUnread = (ch.discussionUnread || 0) + 1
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
    const ch = channels.value.find(c => Number(c.id) === Number(data.channelId))
    if (!ch) return
    for (const bucket of [broadcastMessages.value, discussionMessages.value]) {
      const list = bucket[ch.id]
      if (list) bucket[ch.id] = list.filter(m => Number(m.id) !== Number(data.messageId))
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
    const ch = channels.value.find(c => c.id === Number(data.channelId))
    if (ch && data.memberCount != null) ch.memberCount = data.memberCount
    const myId = Number(localStorage.getItem('userId'))
    if (Number(data.targetUserId) === myId) void fetchChannels()
  }

  function clearUnread(channelId: number) {
    const ch = channels.value.find(c => c.id === channelId)
    if (ch) ch.unreadCount = 0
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
    channels, currentChannelId, activeTab, members, broadcastMessages, discussionMessages, loading,
    currentChannel, totalBroadcastUnread, totalDiscussionUnread,
    initWsListener, fetchChannels, searchSquare, joinChannel, joinByInviteCode, fetchInviteInfo, createChannel,
    fetchMembers, updateChannel, updateAnnouncement, leaveChannel, removeMember, setAdmin, transferOwnership,
    dissolveChannel, regenerateInviteCode, addRobot, fetchJoinRequests, handleJoinRequest,
    setCurrent, onBroadcastMessage, onDiscussionMessage, onEdited, onReactionUpdate, onRecalled, onChannelUpdate,
    onMemberUpdate, clearUnread, clearDiscussionUnread, clearMessages, toggleReaction, editBroadcastMessage,
    refreshMemberCount
  }
})

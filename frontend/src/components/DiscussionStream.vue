<template>
  <div class="stream-container">
    <div v-if="topic" class="topic-bar">
      <strong>相关讨论</strong>
      <el-button link type="primary" @click="emit('source', Number(topic))">查看原广播</el-button>
      <el-button link @click="emit('all')">全部讨论</el-button>
    </div>
    <div class="stream-messages" ref="listRef" @scroll="onScroll">
      <div v-if="loadingMore" class="loading-more"><span class="loading-spinner"></span>加载中…</div>
      <div v-else-if="!hasMore && messages.length" class="loading-more no-more">— 已加载全部讨论 —</div>
      <div v-if="initialLoading" class="stream-loading"><span class="loading-spinner"></span></div>
      <div v-else-if="topicUnavailable" class="stream-empty" role="status">原广播不可查看</div>
      <div v-else-if="!messages.length" class="stream-empty">
        <div class="stream-empty-icon">💬</div>
        <p>还没有人发言，来说点什么吧</p>
      </div>
      <MessageBubble v-for="msg in messages" :key="msg.id" :message="msg" :is-mine="Number(msg.senderId) === myUserId"
        stream="DISCUSSION" :channel-conversation-id="channel?.conversationId" :can-moderate="canModerate" :can-react="true" :can-reply="!paused"
        can-report can-open-topic @report="emit('report', msg.id)" @source="id => emit('source', id)"
        @react="emoji => toggleReaction(msg, emoji)" @reply="startReply" />
    </div>
    <div v-if="!paused && !topicUnavailable" class="discussion-composer">
      <div v-if="replyingTo" class="reply-banner">
        <span class="reply-label">回复 {{ Number(replyingTo.senderId) === myUserId ? '自己' : senderLabel(replyingTo) }}</span>
        <span class="reply-content">{{ replyingTo.content }}</span>
        <button class="reply-close" aria-label="取消回复" @click="cancelReply">✕</button>
      </div>
      <div class="composer-row">
        <!-- @ 提及成员列表：absolute 于 composer 行上方，避免被滚动区裁剪 -->
        <transition name="fade">
          <div v-if="showMentionList && filteredMembers.length" class="mention-list-popover">
            <div v-for="(m, idx) in filteredMembers" :key="m.isAll ? 'all' : m.userId"
              class="mention-item" :class="{ active: idx === mentionIndex, 'all-option': m.isAll }"
              @mousedown.prevent="insertMention(m)">
              <div class="mention-avatar" :style="{ background: m.isAll ? '#F59E0B' : avatarBgOf(m) }">
                {{ displayName(m)?.[0] }}
              </div>
              <span class="mention-name">{{ displayName(m) }}</span>
            </div>
          </div>
        </transition>
        <textarea ref="inputRef" v-model="draft" class="composer-input" rows="1" maxlength="2000" resize="none"
          placeholder="参与讨论，@ 成员或引用回复…" @input="onDraftInput" @keydown="onComposerKeydown"></textarea>
        <el-button type="primary" :disabled="!draft.trim() || sending" @click="send">发送</el-button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import request from '@/utils/request'
import wsClient from '@/utils/websocket'
import { useChannelStore } from '@/stores/channel'
import MessageBubble from './MessageBubble.vue'
import type { Message } from '@/types'

const channelStore = useChannelStore()
const emit = defineEmits<{ report: [messageId: number]; source: [messageId: number]; all: [] }>()
const channel = computed(() => channelStore.currentChannel)
const paused = computed(() => channel.value?.status === 'SUSPENDED')
const topic = computed(() => channelStore.topicMessageId)
const topicHistory = ref<Message[]>([])
const topicUnavailable = ref(false)
const messages = computed(() => {
  const live = channel.value ? channelStore.discussionMessages[channel.value.id] || [] : []
  if (!topic.value) return live
  if (topicUnavailable.value) return []
  const byId = new Map(topicHistory.value.map(row => [row.id, row]))
  for (const message of live) {
    if (String(message.broadcastTopicId) === topic.value) byId.set(message.id, message)
  }
  return [...byId.values()].sort((a, b) => Number(a.id) - Number(b.id))
})
const myUserId = Number(localStorage.getItem('userId'))
const canModerate = computed(() => channel.value?.role === 'OWNER' || channel.value?.role === 'ADMIN')
// 与群聊口径一致：仅管理员可 @全体成员
const canAtAll = computed(() => canModerate.value)

const PAGE_SIZE = 30
const initialLoading = ref(false)
const loadingMore = ref(false)
const hasMore = ref(true)
const listRef = ref<HTMLElement>()
const nearBottom = ref(true)
const draft = ref('')
const sending = ref(false)

// —— 引用回复（需求 AC-03：讨论流支持引用回复）——
const replyingTo = ref<Message | null>(null)

function startReply(msg: Message) {
  replyingTo.value = msg
  inputRef.value?.focus()
}

function cancelReply() {
  replyingTo.value = null
}

function senderLabel(msg: Message) {
  return msg.senderName || channelStore.members.find(row => row.userId === Number(msg.senderId))?.nickname || ''
}

// —— @ 提及（复用群聊 ChatPanel 交互模式）——
const inputRef = ref<HTMLTextAreaElement>()
const showMentionList = ref(false)
const mentionSearch = ref('')
const mentionIndex = ref(0)
const atUserIds = ref<number[]>([])
const atAllActive = ref(false)

interface MentionOption {
  userId: number
  isAll?: boolean
  role?: string | null
  nickname?: string | null
  username?: string
}

const mentionMembers = computed<MentionOption[]>(() =>
  channelStore.members.map(m => ({
    userId: m.userId, role: m.role, nickname: m.nickname, username: m.username,
  })))

const filteredMembers = computed(() => {
  const allOption: MentionOption = { userId: -1, isAll: true, nickname: '全体成员' }
  const base = mentionMembers.value
  if (!mentionSearch.value) return canAtAll.value ? [allOption, ...base] : base
  const search = mentionSearch.value.toLowerCase()
  const filtered = base.filter(m =>
    m.username?.toLowerCase().includes(search) || m.nickname?.toLowerCase().includes(search))
  if (canAtAll.value && '全体成员'.includes(search)) return [allOption, ...filtered]
  return filtered
})

function displayName(m: MentionOption) {
  return (m.isAll ? '全体成员' : (m.nickname || m.username)) || '用户'
}

function avatarBgOf(m: MentionOption) {
  const colors = ['#DBEAFE', '#D1FAE5', '#FCE7F3', '#FEF3C7', '#FEE2E2', '#F3E8FF']
  const name = displayName(m)
  return colors[(name.charCodeAt(0) || 0) % colors.length]
}

function onDraftInput() {
  const target = inputRef.value
  if (!target) return
  const pos = target.selectionStart ?? draft.value.length
  const textBefore = draft.value.substring(0, pos)
  const lastAtIdx = textBefore.lastIndexOf('@')
  if (lastAtIdx !== -1) {
    const searchPart = textBefore.substring(lastAtIdx + 1)
    // @ 后无空格/换行且长度适中时弹出成员选择
    if (!searchPart.includes(' ') && !searchPart.includes('\n') && searchPart.length < 15) {
      showMentionList.value = true
      mentionSearch.value = searchPart
      mentionIndex.value = 0
      autoGrow()
      return
    }
  }
  showMentionList.value = false
  autoGrow()
}

function onComposerKeydown(e: KeyboardEvent) {
  if (e.isComposing || e.keyCode === 229) return
  if (showMentionList.value && filteredMembers.value.length) {
    if (e.key === 'ArrowUp') {
      e.preventDefault()
      mentionIndex.value = (mentionIndex.value - 1 + filteredMembers.value.length) % filteredMembers.value.length
      return
    } else if (e.key === 'ArrowDown') {
      e.preventDefault()
      mentionIndex.value = (mentionIndex.value + 1) % filteredMembers.value.length
      return
    } else if (e.key === 'Enter' || e.key === 'Tab') {
      e.preventDefault()
      const member = filteredMembers.value[mentionIndex.value]
      if (member) insertMention(member)
      return
    } else if (e.key === 'Escape') {
      showMentionList.value = false
      return
    }
  }
  if (e.key === 'Enter' && !e.shiftKey && !e.ctrlKey && !e.altKey && !e.metaKey) {
    e.preventDefault()
    void send()
  }
}

function insertMention(member: MentionOption) {
  const target = inputRef.value
  if (!target) return
  const pos = target.selectionStart ?? draft.value.length
  const textBefore = draft.value.substring(0, pos)
  const textAfter = draft.value.substring(pos)
  const lastAtIdx = textBefore.lastIndexOf('@')
  if (lastAtIdx === -1) return
  const mentionName = displayName(member)
  const newTextBefore = textBefore.substring(0, lastAtIdx) + `@${mentionName} `
  draft.value = newTextBefore + textAfter
  showMentionList.value = false
  if (member.isAll) {
    atAllActive.value = true
  } else if (!atUserIds.value.includes(member.userId)) {
    atUserIds.value.push(member.userId)
  }
  nextTick(() => {
    target.focus()
    target.setSelectionRange(newTextBefore.length, newTextBefore.length)
  })
}

function autoGrow() {
  const target = inputRef.value
  if (!target) return
  target.style.height = 'auto'
  target.style.height = `${Math.min(target.scrollHeight, 120)}px`
}

function onRecall(event: { messageId?: number; channelId?: number }) {
  if (!topic.value || (event.channelId && Number(event.channelId) !== channel.value?.id)) return
  if (String(event.messageId) === topic.value) {
    topicUnavailable.value = true
    topicHistory.value = []
  } else {
    topicHistory.value = topicHistory.value.filter(row => Number(row.id) !== Number(event.messageId))
  }
}
function onVisibility(event: { conversationId?: number; historyClearedThrough?: number }) {
  if (!topic.value || Number(event.conversationId) !== Number(channel.value?.conversationId)) return
  const cutoff = Number(event.historyClearedThrough) || 0
  if (Number(topic.value) <= cutoff) {
    topicUnavailable.value = true
    topicHistory.value = []
  } else topicHistory.value = topicHistory.value.filter(row => row.id > cutoff)
}
wsClient.on('message_recalled', onRecall)
wsClient.on('conversation_visibility_changed', onVisibility)
onBeforeUnmount(() => {
  wsClient.off('message_recalled', onRecall)
  wsClient.off('conversation_visibility_changed', onVisibility)
})

watch([() => channelStore.currentChannelId, topic], () => {
  topicHistory.value = []
  topicUnavailable.value = false
  hasMore.value = true
  nearBottom.value = true
  draft.value = ''
  cancelReply()
  atUserIds.value = []
  atAllActive.value = false
  showMentionList.value = false
  void loadHistory().catch(() => {})
}, { immediate: true })

// 切到讨论 Tab（或留在讨论 Tab 换频道）时推进讨论已读水位
watch([() => channelStore.currentChannelId, () => channelStore.activeTab, () => channelStore.historyMessageId, topic], async ([, tab, history, topicId]) => {
  if (history || topicId || tab !== 'discussion') return
  await nextTick()
  if (messages.value.length) {
    scrollToBottom()
    markDiscussionRead()
  }
})

watch(() => messages.value[messages.value.length - 1]?.id, async () => {
  if (nearBottom.value && !channelStore.historyMessageId && channelStore.activeTab === 'discussion') {
    await nextTick()
    scrollToBottom()
    markDiscussionRead()
  }
})

async function loadHistory(beforeId?: number) {
  const ch = channel.value
  if (!ch?.conversationId) return
  const channelId = ch.id
  const topicId = topic.value
  if (beforeId) loadingMore.value = true
  else initialLoading.value = true
  try {
    const res = await request.get(`/conversation/${ch.conversationId}/messages`, {
      silent: Boolean(topicId), params: { limit: PAGE_SIZE, stream: 'DISCUSSION', topicId, ...(beforeId ? { beforeId } : {}) }
    })
    if (channelStore.currentChannelId !== channelId || topic.value !== topicId || topicUnavailable.value) return
    const bucket = topicId ? topicHistory.value
      : channelStore.discussionMessages[channelId] || (channelStore.discussionMessages[channelId] = [])
    for (const m of (res.data || []) as Message[]) {
      if (!bucket.some(row => Number(row.id) === Number(m.id))) bucket.push(m)
    }
    bucket.sort((a, b) => Number(a.id) - Number(b.id))
    if ((res.data || []).length < PAGE_SIZE) hasMore.value = false
    if (!beforeId) {
      await nextTick()
      scrollToBottom()
      markDiscussionRead()
    }
  } catch (error) {
    if (topicId && topic.value === topicId && channelStore.currentChannelId === channelId) {
      topicUnavailable.value = true
      topicHistory.value = []
    } else throw error
  } finally {
    initialLoading.value = false
    loadingMore.value = false
  }
}

function scrollToBottom() {
  const el = listRef.value
  if (el) el.scrollTop = el.scrollHeight
}

function markDiscussionRead() {
  const ch = channel.value
  if (!ch?.conversationId || channelStore.historyMessageId || topic.value || channelStore.activeTab !== 'discussion') return
  const last = messages.value[messages.value.length - 1]
  if (!last) return
  void request.put('/message/read', { conversationId: ch.conversationId, messageId: Number(last.id), stream: 'DISCUSSION' }).catch(() => {})
}

function onScroll() {
  if (channelStore.historyMessageId) return
  const el = listRef.value
  if (!el) return
  nearBottom.value = el.scrollHeight - el.scrollTop - el.clientHeight < 120
  if (el.scrollTop < 80 && hasMore.value && !loadingMore.value && messages.value.length) {
    void loadHistory(Number(messages.value[0].id)).catch(() => {})
  }
}

async function toggleReaction(msg: Message, emoji: string) {
  try {
    await channelStore.toggleReaction(Number(msg.id), emoji)
  } catch { /* 请求层提示 */ }
}

async function send() {
  const ch = channel.value
  const text = draft.value.trim()
  if (!ch?.conversationId || !text || sending.value || paused.value || topicUnavailable.value) return
  const topicId = topic.value
  // 组装 @ 元数据：过滤掉文本中已被删除的 @；引用回复带 replyId
  const metaObj: Record<string, any> = {}
  if (atAllActive.value && canAtAll.value && text.includes('@全体成员')) metaObj.atAll = true
  const activeAtIds = atUserIds.value.filter(id => {
    const member = channelStore.members.find(row => row.userId === id)
    if (!member) return false
    return text.includes(`@${member.nickname || member.username}`)
  })
  if (activeAtIds.length > 0) metaObj.atUserIds = activeAtIds
  const replyId = replyingTo.value ? Number(replyingTo.value.id) : undefined
  sending.value = true
  try {
    await request.post('/message/send', {
      conversationId: ch.conversationId, content: text, contentType: 'TEXT', stream: 'DISCUSSION',
      meta: Object.keys(metaObj).length ? JSON.stringify(metaObj) : undefined,
      broadcastTopicId: topicId,
      ...(replyId ? { replyId } : {}),
    })
    if (topic.value !== topicId || channelStore.currentChannelId !== ch.id) return
    draft.value = ''
    cancelReply()
    atUserIds.value = []
    atAllActive.value = false
    showMentionList.value = false
    autoGrow()
    await nextTick()
    scrollToBottom()
  } catch (error: any) { channelStore.refreshAfterGovernanceError(error) } finally {
    sending.value = false
  }
}
</script>

<style scoped>
.stream-container { display: flex; flex-direction: column; flex: 1; overflow: hidden; }
.topic-bar { display: flex; align-items: center; gap: 8px; padding: 6px 12px; border-bottom: 1px solid var(--el-border-color-light); }
.stream-messages {
  flex: 1; overflow-y: auto; padding: 16px;
  display: flex; flex-direction: column; gap: 12px;
}
.stream-loading { display: flex; justify-content: center; padding: 24px; }
.stream-empty { text-align: center; color: var(--text-secondary, #6B7280); margin-top: 60px; }
.stream-empty-icon { font-size: 44px; margin-bottom: 8px; }
.stream-empty p { font-size: 13px; }
.loading-more {
  display: flex; align-items: center; justify-content: center; gap: 6px;
  padding: 4px 0; font-size: 11px; color: var(--text-secondary, #6B7280);
}
.loading-more.no-more { color: var(--text-muted, #9CA3AF); }
.loading-spinner {
  display: inline-block; width: 12px; height: 12px;
  border: 2px solid var(--border, #E5E7EB); border-top-color: var(--primary, #4F46E5);
  border-radius: 50%; animation: spin 0.8s linear infinite;
}
@keyframes spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }
.discussion-composer {
  border-top: 1px solid var(--border, #E5E7EB); padding: 12px 16px; flex-shrink: 0;
}
.composer-row { position: relative; display: flex; align-items: flex-end; gap: 8px; }
.composer-input {
  flex: 1; border: 1px solid var(--border, #E5E7EB); border-radius: 8px;
  padding: 8px 10px; font-size: 13px; font-family: inherit; line-height: 1.5;
  background: var(--surface-1, #fff); color: var(--text-primary, #111827);
  overflow-y: auto; min-height: 36px;
}
.composer-input:focus { outline: none; border-color: var(--primary, #4F46E5); }
.reply-banner {
  display: flex; align-items: center; gap: 8px; margin-bottom: 8px;
  padding: 6px 10px; background: var(--surface-3, #F3F4F6);
  border-left: 3px solid var(--primary, #4F46E5); border-radius: 6px;
}
.reply-label { flex-shrink: 0; font-size: 11px; color: var(--primary, #4F46E5); font-weight: 600; }
.reply-content {
  flex: 1; font-size: 12px; color: var(--text-secondary, #6B7280);
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.reply-close {
  flex-shrink: 0; border: none; background: transparent; cursor: pointer;
  color: var(--text-muted, #9CA3AF); font-size: 13px; padding: 2px 4px; border-radius: 4px;
}
.reply-close:hover { color: var(--text-primary, #111827); background: var(--surface-2, #E5E7EB); }
.mention-list-popover {
  position: absolute; bottom: 100%; left: 0; margin-bottom: 8px;
  width: 180px; max-height: 240px; overflow-y: auto;
  background: white; border: 1px solid var(--border, #E5E7EB);
  border-radius: 12px; box-shadow: 0 10px 25px rgba(0,0,0,0.1);
  z-index: 1000; padding: 6px;
}
.mention-item {
  display: flex; align-items: center; gap: 10px; padding: 8px 10px;
  border-radius: 8px; cursor: pointer; transition: background 0.1s;
}
.mention-item:hover, .mention-item.active { background: var(--surface-3, #F3F4F6); }
.mention-item.active { outline: 1px solid var(--primary, #4F46E5); }
.mention-avatar {
  width: 24px; height: 24px; border-radius: 50%; display: flex;
  align-items: center; justify-content: center; font-size: 10px; color: #4F46E5; font-weight: 600;
}
.mention-name { font-size: 13px; color: var(--text-primary, #111827); font-weight: 500; }
.fade-enter-active, .fade-leave-active { transition: opacity 0.12s ease; }
.fade-enter-from, .fade-leave-to { opacity: 0; }
</style>

<template>
  <div class="stream-container">
    <div class="stream-messages" ref="listRef" @scroll="onScroll">
      <div v-if="loadingMore" class="loading-more"><span class="loading-spinner"></span>加载中…</div>
      <div v-else-if="!hasMore && messages.length" class="loading-more no-more">— 已加载全部讨论 —</div>
      <div v-if="initialLoading" class="stream-loading"><span class="loading-spinner"></span></div>
      <div v-else-if="!messages.length" class="stream-empty">
        <div class="stream-empty-icon">💬</div>
        <p>还没有人发言，来说点什么吧</p>
      </div>
      <MessageBubble v-for="msg in messages" :key="msg.id" :message="msg" :is-mine="Number(msg.senderId) === myUserId"
        stream="DISCUSSION" :can-moderate="canModerate" :can-react="true" @react="emoji => toggleReaction(msg, emoji)" />
    </div>
    <div class="discussion-composer">
      <el-input v-model="draft" type="textarea" :autosize="{ minRows: 1, maxRows: 5 }" maxlength="2000" resize="none"
        placeholder="参与讨论…" @keydown.enter.exact.prevent="send" />
      <el-button type="primary" :disabled="!draft.trim() || sending" @click="send">发送</el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import request from '@/utils/request'
import { useChannelStore } from '@/stores/channel'
import MessageBubble from './MessageBubble.vue'
import type { Message } from '@/types'

const channelStore = useChannelStore()
const channel = computed(() => channelStore.currentChannel)
const messages = computed(() => channel.value ? channelStore.discussionMessages[channel.value.id] || [] : [])
const myUserId = Number(localStorage.getItem('userId'))
const canModerate = computed(() => channel.value?.role === 'OWNER' || channel.value?.role === 'ADMIN')

const PAGE_SIZE = 30
const initialLoading = ref(false)
const loadingMore = ref(false)
const hasMore = ref(true)
const listRef = ref<HTMLElement>()
const nearBottom = ref(true)
const draft = ref('')
const sending = ref(false)

watch(() => channelStore.currentChannelId, () => {
  hasMore.value = true
  nearBottom.value = true
  void loadHistory().catch(() => {})
}, { immediate: true })

// 切到讨论 Tab（或留在讨论 Tab 换频道）时推进讨论已读水位
watch([() => channelStore.currentChannelId, () => channelStore.activeTab], async ([, tab]) => {
  if (tab !== 'discussion') return
  await nextTick()
  if (messages.value.length) {
    scrollToBottom()
    markDiscussionRead()
  }
})

watch(() => messages.value[messages.value.length - 1]?.id, async () => {
  if (nearBottom.value) {
    await nextTick()
    scrollToBottom()
    markDiscussionRead()
  }
})

async function loadHistory(beforeId?: number) {
  const ch = channel.value
  if (!ch?.conversationId) return
  const channelId = ch.id
  if (beforeId) loadingMore.value = true
  else initialLoading.value = true
  try {
    const res = await request.get(`/conversation/${ch.conversationId}/messages`, {
      params: { limit: PAGE_SIZE, stream: 'DISCUSSION', ...(beforeId ? { beforeId } : {}) }
    })
    if (channelStore.currentChannelId !== channelId) return
    const bucket = channelStore.discussionMessages[channelId] || (channelStore.discussionMessages[channelId] = [])
    for (const m of (res.data || []) as Message[]) {
      if (!bucket.some(row => Number(row.id) === Number(m.id))) bucket.push(m)
    }
    bucket.sort((a, b) => Number(a.id) - Number(b.id))
    if ((res.data || []).length < PAGE_SIZE) hasMore.value = false
    if (!beforeId) {
      await nextTick()
      scrollToBottom()
    }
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
  if (!ch?.conversationId) return
  const last = messages.value[messages.value.length - 1]
  if (!last) return
  void request.put('/message/read', { conversationId: ch.conversationId, messageId: Number(last.id), stream: 'DISCUSSION' }).catch(() => {})
}

function onScroll() {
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
  if (!ch?.conversationId || !text || sending.value) return
  sending.value = true
  try {
    await request.post('/message/send', { conversationId: ch.conversationId, content: text, contentType: 'TEXT', stream: 'DISCUSSION' })
    draft.value = ''
    await nextTick()
    scrollToBottom()
  } catch { /* 请求层提示 */ } finally {
    sending.value = false
  }
}
</script>

<style scoped>
.stream-container { display: flex; flex-direction: column; flex: 1; overflow: hidden; }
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
  display: flex; align-items: flex-end; gap: 8px;
}
</style>

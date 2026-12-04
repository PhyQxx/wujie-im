<template>
  <div class="stream-container">
    <div class="stream-messages" ref="listRef" @scroll="onScroll">
      <div v-if="loadingMore" class="loading-more"><span class="loading-spinner"></span>加载中…</div>
      <div v-else-if="!hasMore && messages.length" class="loading-more no-more">— 已加载全部广播 —</div>
      <div v-if="initialLoading" class="stream-loading"><span class="loading-spinner"></span></div>
      <div v-else-if="!messages.length" class="stream-empty">
        <div class="stream-empty-icon">📢</div>
        <p v-if="canModerate">还没有广播，发布第一条公告吧</p>
        <p v-else>暂无广播消息</p>
      </div>
      <MessageBubble v-for="msg in messages" :key="msg.id" :message="msg" :is-mine="Number(msg.senderId) === myUserId"
        stream="BROADCAST" :can-edit="canModerate" :can-moderate="canModerate" :can-react="true"
        @react="emoji => toggleReaction(msg, emoji)" @edit="content => openEdit(msg, content)" />
    </div>
    <div v-if="canModerate" class="broadcast-composer">
      <el-input v-model="draft" type="textarea" :rows="2" maxlength="2000" resize="none"
        placeholder="发布广播，全体成员可见…" @keydown.enter.exact.prevent="publish" />
      <div class="composer-footer">
        <span class="composer-hint">Enter 发布，Shift+Enter 换行</span>
        <el-button type="primary" :disabled="!draft.trim() || publishing" @click="publish">发布</el-button>
      </div>
    </div>
    <div v-else-if="messages.length" class="broadcast-readonly-hint">仅频道主与管理员可发布广播</div>
    <el-dialog v-model="editOpen" title="编辑广播消息" width="480px">
      <el-input v-model="editDraft" type="textarea" :rows="4" maxlength="2000" show-word-limit />
      <template #footer>
        <el-button @click="editOpen = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/utils/request'
import { useChannelStore } from '@/stores/channel'
import MessageBubble from './MessageBubble.vue'
import type { Message } from '@/types'

const channelStore = useChannelStore()
const channel = computed(() => channelStore.currentChannel)
const messages = computed(() => channel.value ? channelStore.broadcastMessages[channel.value.id] || [] : [])
const myUserId = Number(localStorage.getItem('userId'))
const canModerate = computed(() => channel.value?.role === 'OWNER' || channel.value?.role === 'ADMIN')

const PAGE_SIZE = 30
const initialLoading = ref(false)
const loadingMore = ref(false)
const hasMore = ref(true)
const listRef = ref<HTMLElement>()
const nearBottom = ref(true)
const draft = ref('')
const publishing = ref(false)

const editOpen = ref(false)
const editDraft = ref('')
const editingId = ref<number>()
const saving = ref(false)

watch(() => channelStore.currentChannelId, () => {
  hasMore.value = true
  nearBottom.value = true
  void loadHistory().catch(() => {})
}, { immediate: true })

watch(() => messages.value[messages.value.length - 1]?.id, async () => {
  if (nearBottom.value) {
    await nextTick()
    scrollToBottom()
    markBroadcastRead()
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
      params: { limit: PAGE_SIZE, stream: 'BROADCAST', ...(beforeId ? { beforeId } : {}) }
    })
    if (channelStore.currentChannelId !== channelId) return
    const bucket = channelStore.broadcastMessages[channelId] || (channelStore.broadcastMessages[channelId] = [])
    for (const m of (res.data || []) as Message[]) {
      if (!bucket.some(row => Number(row.id) === Number(m.id))) bucket.push(m)
    }
    bucket.sort((a, b) => Number(a.id) - Number(b.id))
    if ((res.data || []).length < PAGE_SIZE) hasMore.value = false
    if (!beforeId) {
      await nextTick()
      scrollToBottom()
      markBroadcastRead()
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

function markBroadcastRead() {
  const ch = channel.value
  if (!ch?.conversationId) return
  const last = messages.value[messages.value.length - 1]
  if (!last) return
  void request.put('/message/read', { conversationId: ch.conversationId, messageId: Number(last.id), stream: 'BROADCAST' }).catch(() => {})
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

function openEdit(msg: Message, content: string) {
  editingId.value = Number(msg.id)
  editDraft.value = content
  editOpen.value = true
}

async function saveEdit() {
  if (!editingId.value || !editDraft.value.trim()) return
  saving.value = true
  try {
    await channelStore.editBroadcastMessage(editingId.value, editDraft.value.trim())
    const msg = messages.value.find(m => Number(m.id) === editingId.value)
    if (msg) {
      msg.content = editDraft.value.trim()
      msg.edited = 1
      msg.editedAt = new Date().toISOString()
    }
    editOpen.value = false
    ElMessage.success('广播已更新')
  } catch { /* 请求层提示 */ } finally {
    saving.value = false
  }
}

async function publish() {
  const ch = channel.value
  const text = draft.value.trim()
  if (!ch?.conversationId || !text || publishing.value) return
  publishing.value = true
  try {
    await request.post('/message/send', { conversationId: ch.conversationId, content: text, contentType: 'TEXT', stream: 'BROADCAST' })
    draft.value = ''
    await nextTick()
    scrollToBottom()
  } catch { /* 请求层提示 */ } finally {
    publishing.value = false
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
.broadcast-composer { border-top: 1px solid var(--border, #E5E7EB); padding: 12px 16px; flex-shrink: 0; }
.composer-footer { display: flex; align-items: center; justify-content: space-between; margin-top: 8px; }
.composer-hint { font-size: 11px; color: var(--text-muted, #9CA3AF); }
.broadcast-readonly-hint {
  text-align: center; padding: 8px; font-size: 11px; color: var(--text-muted, #9CA3AF);
  border-top: 1px solid var(--border, #E5E7EB); flex-shrink: 0;
}
</style>

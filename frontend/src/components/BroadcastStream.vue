<template>
  <div class="stream-container">
    <div class="stream-messages" ref="listRef" @scroll="onScroll">
      <div v-if="loadingMore" class="loading-more"><span class="loading-spinner"></span>加载中…</div>
      <div v-else-if="!hasMore && messages.length" class="loading-more no-more">— 已加载全部广播 —</div>
      <div v-if="initialLoading" class="stream-loading"><span class="loading-spinner"></span></div>
      <div v-else-if="!messages.length" class="stream-empty">
        <AppIcon name="megaphone" :size="44" class="stream-empty-icon" />
        <p v-if="canPublish">还没有广播，发布第一条公告吧</p>
        <p v-else>暂无广播消息</p>
      </div>
      <MessageBubble v-for="msg in messages" :key="msg.id" :message="msg" :is-mine="Number(msg.senderId) === myUserId"
        stream="BROADCAST" :channel-conversation-id="channel?.conversationId" :can-edit="canModerate" :can-moderate="canModerate" :can-react="true"
        :can-pin="canPublish && channel?.pinnedMessageId !== msg.id" @pin="pin(msg)"
        can-report can-open-topic @report="emit('report', msg.id)" @topic="emit('topic', msg.id)"
        @react="emoji => toggleReaction(msg, emoji)" @edit="content => openEdit(msg, content)" />
    </div>
    <div v-if="canPublish" class="broadcast-composer">
      <ul v-if="queuedFiles.length" class="broadcast-attachments" aria-label="待发附件">
        <li v-for="entry in queuedFiles" :key="entry.id">
          <span>{{ entry.file.name }} <small v-if="entry.error" role="alert">{{ entry.error }}</small>
            <small v-else-if="queueBusy">{{ entry.progress }}%</small></span>
          <el-button link :aria-label="`移除 ${entry.file.name}`" :disabled="queueBusy" @click="removeFile(entry.id)">移除</el-button>
        </li>
      </ul>
      <el-input v-model="draft" type="textarea" :rows="2" maxlength="2000" resize="none" :disabled="busy"
        placeholder="发布广播，全体成员可见…" @keydown.enter.exact="publishOnEnter" />
      <div class="composer-footer">
        <div class="composer-tools">
          <input ref="imageInput" type="file" accept="image/png,image/jpeg,image/gif,image/webp" multiple hidden aria-label="选择图片" @change="selectFiles($event, true)" />
          <input ref="fileInput" type="file" multiple hidden aria-label="选择文件" @change="selectFiles($event, false)" />
          <el-button size="small" :disabled="busy" @click="imageInput?.click()">图片</el-button>
          <el-button size="small" :disabled="busy" @click="fileInput?.click()">文件</el-button>
          <el-button size="small" :disabled="busy" @click="codeOpen = true">代码</el-button>
          <el-button v-if="stickers.availability?.enabled" size="small" :disabled="busy" @click="stickerOpen = true">贴纸</el-button>
        </div>
        <el-button type="primary" :loading="busy" :disabled="!draft.trim() && !queuedFiles.length" @click="publish">发布</el-button>
      </div>
    </div>
    <div v-else-if="!canModerate && messages.length && channel?.status !== 'SUSPENDED'" class="broadcast-readonly-hint">仅频道主与管理员可发布广播</div>
    <el-dialog v-if="canPublish" v-model="codeOpen" title="发布代码" width="min(480px, 90vw)">
      <el-input v-model="codeDraft" type="textarea" :rows="8" maxlength="8000" placeholder="输入代码" />
      <template #footer>
        <el-button @click="codeOpen = false">取消</el-button>
        <el-button type="primary" :loading="busy" :disabled="!codeDraft.trim()" @click="publishCode">发布代码</el-button>
      </template>
    </el-dialog>
    <el-dialog v-if="canPublish && stickers.availability?.enabled" v-model="stickerOpen" title="发布贴纸" width="min(440px, 90vw)">
      <StickerPicker :open="stickerOpen" :emojis="broadcastEmojis" initial="personal"
        @close="stickerOpen = false" @emoji="addEmoji" @sticker="publishSticker" @market="openStickerMarket"
        @personal="stickerOpen = false; personalStickerOpen = true" @library="stickerOpen = false; stickerLibraryOpen = true" />
    </el-dialog>
    <StickerPersonalEditor v-if="canPublish && stickers.availability?.enabled" v-model="personalStickerOpen" @saved="stickerOpen = true" />
    <StickerLibraryDrawer v-if="canPublish && stickers.availability?.enabled" v-model="stickerLibraryOpen" @pack="openStickerMarket" />
    <el-dialog v-model="editOpen" title="编辑广播消息" width="min(480px, 92vw)">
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
import { useRouter } from 'vue-router'
import request from '@/utils/request'
import { useChannelStore } from '@/stores/channel'
import { useStickerStore } from '@/stores/sticker'
import { useAttachmentQueue } from '@/utils/attachmentQueue'
import MessageBubble from './MessageBubble.vue'
import AppIcon from './AppIcon.vue'
import StickerPicker from './sticker/StickerPicker.vue'
import StickerPersonalEditor from './sticker/StickerPersonalEditor.vue'
import StickerLibraryDrawer from './sticker/StickerLibraryDrawer.vue'
import type { Message } from '@/types'
import type { StickerTile } from '@/api/sticker'

const channelStore = useChannelStore()
const emit = defineEmits<{ report: [messageId: number]; topic: [messageId: number] }>()
const stickers = useStickerStore()
const router = useRouter()
const channel = computed(() => channelStore.currentChannel)
const messages = computed(() => channel.value ? channelStore.broadcastMessages[channel.value.id] || [] : [])
const myUserId = Number(localStorage.getItem('userId'))
const canModerate = computed(() => channel.value?.role === 'OWNER' || channel.value?.role === 'ADMIN')
const canPublish = computed(() => canModerate.value && channel.value?.status !== 'SUSPENDED')

const PAGE_SIZE = 30
const initialLoading = ref(false)
const loadingMore = ref(false)
const hasMore = ref(true)
const listRef = ref<HTMLElement>()
const nearBottom = ref(true)
const draft = ref('')
const publishing = ref(false)
const { items: queuedFiles, busy: queueBusy, add: addFiles, remove: removeFile, send: sendFiles } =
  useAttachmentQueue(computed(() => channel.value?.conversationId))
const busy = computed(() => publishing.value || queueBusy.value)
const imageInput = ref<HTMLInputElement>()
const fileInput = ref<HTMLInputElement>()
const codeOpen = ref(false)
const codeDraft = ref('')
const stickerOpen = ref(false)
const personalStickerOpen = ref(false)
const stickerLibraryOpen = ref(false)
const broadcastEmojis = ['😀', '😂', '❤️', '👍', '🎉', '😊', '👏', '🙏']

const editOpen = ref(false)
const editDraft = ref('')
const editingId = ref<number>()
const saving = ref(false)

watch(canPublish, enabled => {
  if (!enabled) {
    codeOpen.value = false
    stickerOpen.value = false
    personalStickerOpen.value = false
    stickerLibraryOpen.value = false
  }
})

watch(() => channelStore.currentChannelId, () => {
  hasMore.value = true
  nearBottom.value = true
  draft.value = ''
  codeDraft.value = ''
  codeOpen.value = false
  stickerOpen.value = false
  editOpen.value = false
}, { immediate: true })

const lastMessageId = computed(() => messages.value[messages.value.length - 1]?.id)
let pendingRead = 0
watch([lastMessageId, () => channelStore.broadcastDrawerOpen, () => channelStore.historyMessageId], async ([, open, history], [, oldOpen, oldHistory]) => {
  if (history || !open) return
  const drawerJustOpened = open !== oldOpen
  if (drawerJustOpened && !messages.value.length && hasMore.value) await loadHistory().catch(() => {})
  if (!drawerJustOpened && !oldHistory && !nearBottom.value) return
  scrollToBottom()
  void markBroadcastRead()
}, { flush: 'post' })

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
      void markBroadcastRead()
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

async function markBroadcastRead() {
  const ch = channel.value
  const messageId = Number(lastMessageId.value)
  if (!ch?.conversationId || channelStore.historyMessageId || channelStore.topicMessageId || !channelStore.broadcastDrawerOpen
    || !messageId || pendingRead === messageId) return
  pendingRead = messageId
  try {
    await request.put('/message/read', { conversationId: ch.conversationId, messageId, stream: 'BROADCAST' })
    if (channel.value?.id === ch.id && Number(lastMessageId.value) === messageId) channelStore.clearUnread(ch.id)
  } catch { /* 保留未读状态，用户下次打开广播时重新同步。 */ }
  finally { if (pendingRead === messageId) pendingRead = 0 }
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

async function pin(message: Message) {
  if (channel.value) await channelStore.pinBroadcast(channel.value.id, message.id).catch(() => {})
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
  if (!ch?.conversationId || !canPublish.value || busy.value) return
  if (queuedFiles.value.length) {
    const name = queuedFiles.value.map(entry => entry.file.name).join('、').slice(0, 450)
    const contentType = text ? 'TEXT' : queuedFiles.value.every(entry => entry.image) ? 'IMAGE' : 'FILE'
    try {
      await sendFiles(ch.conversationId, async (attachmentIds, clientMsgId, signal) => {
        await request.post('/message/send', {
          conversationId: ch.conversationId, stream: 'BROADCAST', content: text || name, contentType,
          attachmentIds, meta: JSON.stringify({ clientMsgId })
        }, { signal })
        if (channel.value?.id === ch.id) draft.value = ''
      })
    } catch (error: any) { channelStore.refreshAfterGovernanceError(error) }
    return
  }
  if (text && await sendBroadcast(text, 'TEXT') && channel.value?.id === ch.id) draft.value = ''
}

function selectFiles(event: Event, onlyImages: boolean) {
  const input = event.target as HTMLInputElement
  addFiles(Array.from(input.files || []), onlyImages)
  input.value = ''
}

function publishOnEnter(event: KeyboardEvent) {
  if (event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  void publish()
}

async function sendBroadcast(content: string, contentType: Message['contentType'], stickerItemId?: number) {
  const conversationId = channel.value?.conversationId
  if (!conversationId || !canPublish.value || busy.value) return false
  publishing.value = true
  try {
    await request.post('/message/send', { conversationId, content, contentType, stickerItemId, stream: 'BROADCAST' })
    return true
  } catch (error: any) {
    channelStore.refreshAfterGovernanceError(error)
    return false
  } finally {
    publishing.value = false
  }
}

async function publishCode() {
  if (codeDraft.value.trim() && await sendBroadcast(codeDraft.value, 'CODE')) {
    codeDraft.value = ''
    codeOpen.value = false
  }
}

async function publishSticker(item: StickerTile) {
  if (await sendBroadcast(`[贴纸] ${item.label}`, 'STICKER', item.id)) {
    stickerOpen.value = false
    void stickers.refresh(true).catch(() => {})
  }
}

function addEmoji(emoji: string) {
  if (draft.value.length + emoji.length <= 2000) draft.value += emoji
  stickerOpen.value = false
}

function openStickerMarket(pack?: number) {
  stickerOpen.value = false
  stickerLibraryOpen.value = false
  void router.push({ name: 'StickerMarket', query: pack ? { pack: String(pack) } : {} })
}
</script>

<style scoped>
.stream-container { display: flex; flex-direction: column; flex: 1; overflow: hidden; }
.stream-messages {
  flex: 1; overflow-y: auto; padding: 16px;
  display: flex; flex-direction: column; gap: 12px;
}
.stream-loading { display: flex; justify-content: center; padding: 24px; }
.stream-empty { text-align: center; color: var(--text-secondary); margin-top: 60px; }
.stream-empty-icon { margin-bottom: 8px; }
.stream-empty p { font-size: 13px; }
.loading-more {
  display: flex; align-items: center; justify-content: center; gap: 6px;
  padding: 4px 0; font-size: 11px; color: var(--text-secondary);
}
.loading-more.no-more { color: var(--text-muted); }
.loading-spinner {
  display: inline-block; width: 12px; height: 12px;
  border: 2px solid var(--border); border-top-color: var(--primary);
  border-radius: 50%; animation: spin 0.8s linear infinite;
}
@keyframes spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }
.broadcast-composer { border-top: 1px solid var(--border); padding: 12px 16px; flex-shrink: 0; }
.composer-footer { display: flex; align-items: center; justify-content: space-between; margin-top: 8px; }
.composer-tools { display: flex; flex-wrap: wrap; gap: 6px; }
.composer-tools .el-button { margin: 0; }
.broadcast-attachments { padding: 0; margin: 0 0 8px; max-height: 130px; overflow: auto; }
.broadcast-attachments li { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.broadcast-attachments small { color: var(--text-secondary); }
.broadcast-readonly-hint {
  text-align: center; padding: 8px; font-size: 11px; color: var(--text-muted);
  border-top: 1px solid var(--border); flex-shrink: 0;
}
</style>

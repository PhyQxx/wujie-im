<template>
  <div class="assets">
    <el-radio-group v-model="kind" aria-label="资料类型" size="small">
      <el-radio-button label="FILE">文件</el-radio-button>
      <el-radio-button label="IMAGE">图片</el-radio-button>
      <el-radio-button label="LINK">链接</el-radio-button>
    </el-radio-group>
    <el-input v-model="keyword" :placeholder="kind === 'LINK' ? '搜索域名' : '搜索名称'" aria-label="搜索资料" clearable />
    <el-select v-model="senderId" aria-label="资料发送者" placeholder="所有发送者" filterable clearable>
      <el-option v-for="sender in senders" :key="sender.id" :value="sender.id" :label="sender.nickname || sender.username" />
    </el-select>
    <el-date-picker v-model="dates" class="date-range" type="daterange" value-format="YYYY-MM-DD"
      start-placeholder="开始日期" end-placeholder="结束日期" />
    <div v-if="error" role="status">资料加载失败 <el-button link @click="load(false)">重试</el-button></div>
    <div v-else-if="!busy && !rows.length" role="status">暂无相关资料</div>
    <article v-for="row in rows" :key="row.id">
      <strong>{{ row.preview }}</strong>
      <small>{{ [fileSize(row.size), row.sender, row.time && formatMessageTime(row.time)].filter(Boolean).join(' · ') }}</small>
      <el-button v-if="row.attachmentId || (row.kind === 'IMAGE' && safeHttpLink(row.url))" link @click="open(row)">{{ kind === 'IMAGE' ? '预览' : '下载' }}</el-button>
      <a v-else-if="safeHttpLink(row.url)" :href="safeHttpLink(row.url)" target="_blank" rel="noopener noreferrer">打开</a>
      <el-button link @click="row.messageId && emit('locate', row.messageId)">定位消息</el-button>
    </article>
    <el-button v-if="next" :loading="busy" @click="load(true)">加载更多</el-button>
    <el-dialog v-model="showPreview" title="图片预览" width="min(800px, 94vw)" append-to-body @closed="clearPreview"
      @keydown.left.prevent="showImage(previewIndex - 1)" @keydown.right.prevent="showImage(previewIndex + 1)">
      <img v-if="previewUrl" :src="previewUrl" :alt="previewAlt" class="preview" />
      <div class="controls">
        <el-button :disabled="previewIndex <= 0" @click="showImage(previewIndex - 1)">上一张</el-button>
        <el-button :disabled="previewIndex >= rows.length - 1" @click="showImage(previewIndex + 1)">下一张</el-button>
      </div>
    </el-dialog>
  </div>
</template>
<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { useConversationStore } from '@/stores/conversation'
import { useGroupStore } from '@/stores/group'
import { useUserStore } from '@/stores/user'
import type { User } from '@/types'
import request from '@/utils/request'
import { downloadAsset, fileSize, safeHttpLink, type SearchRow } from '@/utils/desktop'
import { formatMessageTime } from '@/utils/messageTime'
import wsClient from '@/utils/websocket'
const props = defineProps<{ conversationId: number }>()
const emit = defineEmits<{ locate: [id: string] }>()
const conversations = useConversationStore()
const groups = useGroupStore()
const user = useUserStore()
const senderId = ref<number>()
const dates = ref<string[]>()
const senders = computed(() => {
  const c = conversations.currentConversation
  const candidates: (User | undefined | null)[] = c?.type === 'GROUP' ? groups.members.map(row => row.user) : [c?.targetUser, user.currentUser]
  return [...new Map(candidates.filter((item): item is User => !!item).map(item => [item.id,item])).values()]
})
const kind = ref('FILE')
const keyword = ref('')
const rows = ref<SearchRow[]>([])
const next = ref('')
const busy = ref(false)
const error = ref(false)
const showPreview = ref(false)
const previewUrl = ref('')
const previewAlt = ref('')
const previewIndex = ref(-1)
let timer: ReturnType<typeof setTimeout> | undefined
let controller: AbortController | undefined
let version = 0
let previewVersion = 0
function clearPreview() { previewVersion++; if (previewUrl.value.startsWith('blob:')) URL.revokeObjectURL(previewUrl.value); previewUrl.value = '' }
function asset(row: SearchRow) { return { id: row.attachmentId!, kind: row.kind, name: row.preview || '附件', size: row.size || 0 } }
async function showImage(index: number) {
  const row = rows.value[index]
  if (!row || !row.messageId) return
  clearPreview()
  const version = previewVersion
  const url = row.attachmentId ? await downloadAsset(props.conversationId, row.messageId, asset(row), true) : safeHttpLink(row.url)
  if (version !== previewVersion) { if (url?.startsWith('blob:')) URL.revokeObjectURL(url); return }
  previewUrl.value = url || ''
  previewAlt.value = row.preview || '图片'
  previewIndex.value = index
  showPreview.value = true
}
async function open(row: SearchRow) {
  if (row.kind === 'IMAGE') await showImage(rows.value.indexOf(row))
  else if (row.attachmentId && row.messageId) await downloadAsset(props.conversationId, row.messageId, asset(row))
}
async function load(more: boolean) {
  controller?.abort()
  controller = new AbortController()
  const current = ++version
  busy.value = true
  error.value = false
  try {
    const response = await request.get('/desktop/search', { silent: true, signal: controller.signal,
      params: { category: 'ASSET', conversationId: props.conversationId, kind: kind.value, q: keyword.value.trim(),
        senderId: senderId.value, from: dates.value?.[0] ? dates.value[0] + 'T00:00:00' : undefined,
        until: dates.value?.[1] ? dates.value[1] + 'T23:59:59' : undefined, cursor: more ? next.value : undefined } })
    if (current !== version) return
    rows.value = more ? [...rows.value, ...response.data.items] : response.data.items
    next.value = response.data.nextCursor
  } catch { if (current === version) error.value = true }
  finally { if (current === version) busy.value = false }
}
watch(() => props.conversationId, () => { senderId.value = undefined })
watch([() => props.conversationId, kind, keyword, senderId, dates], () => {
  controller?.abort()
  version++
  clearTimeout(timer)
  rows.value = []; next.value = ''; showPreview.value = false
  timer = setTimeout(() => void load(false), 160)
}, { immediate: true })
function refresh() {
  clearTimeout(timer)
  timer = setTimeout(() => void load(false), 160)
}
function onMessage(data: { conversationId?: number }) {
  if (String(data?.conversationId) === String(props.conversationId)) refresh()
}
function onRecall(data: number | { messageId?: number }) {
  const id = typeof data === 'number' ? data : data?.messageId
  if (rows.value.some(row => row.messageId === String(id))) {
    rows.value = rows.value.filter(row => row.messageId !== String(id))
    showPreview.value = false
    refresh()
  }
}
wsClient.on('message_recalled', onRecall)
wsClient.on('message', onMessage)
onUnmounted(() => {
  clearTimeout(timer); controller?.abort(); clearPreview()
  wsClient.off('message_recalled', onRecall); wsClient.off('message', onMessage)
})
</script>
<style scoped>
.assets { padding:12px; display:grid; gap:10px; align-content:start; overflow:auto }
.assets :deep(.el-date-editor) { width:100% }
.assets article { border-bottom:1px solid var(--border); padding-bottom:8px; overflow-wrap:anywhere }
.assets small { display:block; color:var(--text-secondary); margin-top:4px }
.assets a { margin-right:8px }
.preview { display:block; max-width:100%; max-height:60vh; margin:auto }
.controls { display:flex; justify-content:center; margin-top:12px }
</style>

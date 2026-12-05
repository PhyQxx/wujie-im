<template>
  <el-dialog v-model="visible" :title="mentionsMode ? '提及我' : '消息提醒'" width="min(640px, 94vw)" @open="reload">
    <template v-if="mentionsMode">
      <div class="inbox-controls">
        <el-radio-group v-model="handled" aria-label="提及状态"><el-radio-button label="open">待处理</el-radio-button>
          <el-radio-button label="handled">已处理</el-radio-button></el-radio-group>
        <el-select v-model="groupId" aria-label="筛选群聊" placeholder="全部群聊和频道" clearable filterable>
          <el-option v-for="c in groups" :key="c.typeId" :label="conversationTitle(c)" :value="c.typeId" />
        </el-select>
        <el-button v-if="mentions.length && handled === 'open'" @click="setHandled(mentions.map(row => row.messageId), true)">本页标为已处理</el-button>
      </div>
      <el-empty v-if="!mentions.length && !loading" description="暂无提及" />
      <article v-for="row in mentions" :key="row.messageId">
        <strong>{{ row.group }}</strong><small>{{ row.sender }}</small><p>{{ row.preview }}</p>
        <el-button link @click="locate(row)">查看原消息</el-button>
        <el-button link @click="setHandled([row.messageId], !row.handled)">{{ row.handled ? '标为待处理' : '标为已处理' }}</el-button>
      </article>
    </template>
    <template v-else>
      <form v-if="reminderSource" class="inbox-controls" @submit.prevent="create">
        <el-button @click="due = new Date(Date.now() + 15 * 60000)">15 分钟后</el-button>
        <el-button @click="tomorrow">明天上午</el-button>
        <el-date-picker v-model="due" type="datetime" placeholder="自定义提醒时间" aria-label="提醒时间" />
        <el-button type="primary" native-type="submit" :disabled="!due" :loading="saving">设定提醒</el-button>
      </form>
      <el-empty v-if="!reminders.length && !loading" description="暂无消息提醒" />
      <article v-for="row in reminders" :key="row.id">
        <strong>{{ new Date(row.dueAt).toLocaleString() }}</strong><small>{{ row.state === 'FIRED' ? '已提醒' : '待提醒' }}</small>
        <el-button link @click="locate(row)">查看原消息</el-button>
        <el-button link @click="change(row, 'RESCHEDULE', new Date(Date.now() + 15 * 60000))">延后 15 分钟</el-button>
        <el-button link @click="change(row, 'COMPLETE')">完成</el-button>
        <el-button link @click="change(row, 'CANCEL')">取消提醒</el-button>
      </article>
    </template>
    <p v-if="error" role="status">读取失败 <el-button link @click="reload">重试</el-button></p>
    <p v-if="loading" role="status">正在加载…</p>
    <el-button v-if="hasMore" :loading="loading" @click="load(true)">加载更多</el-button>
  </el-dialog>
</template>
<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '@/utils/request'
import { conversationTitle, desktopId, navigateMessage, panels, reminderSource } from '@/utils/desktop'
import { useConversationStore } from '@/stores/conversation'
import wsClient from '@/utils/websocket'
interface Source { conversationId: string; messageId: string; channelId?: string | null }
interface Mention extends Source { group: string; sender: string; preview: string; handled: boolean }
interface Reminder extends Source { id: string; state: string; version: number; dueAt: string }
const router = useRouter()
const conversationStore = useConversationStore()
const groups = computed(() => conversationStore.conversations.filter(c => c.type === 'GROUP'))
const mentionsMode = computed(() => panels.value === 'mentions')
const visible = computed({ get: () => mentionsMode.value || panels.value === 'reminders', set: open => { if (!open) panels.value = null } })
const handled = ref('open')
const groupId = ref<number>()
const mentions = ref<Mention[]>([])
const reminders = ref<Reminder[]>([])
const loading = ref(false)
const saving = ref(false)
const error = ref(false)
const hasMore = ref(false)
const due = ref<Date>()
let version = 0
let id = ''
watch(reminderSource, source => { if (source) { due.value = undefined; id = desktopId() } })
watch([handled, groupId], () => { if (mentionsMode.value) void reload() })
watch(visible, open => { if (!open) { reminderSource.value = undefined; version++ } })
function tomorrow() {
  const date = new Date()
  date.setDate(date.getDate() + 1)
  date.setHours(9, 0, 0, 0)
  due.value = date
}
function reload() { return load(false) }
async function load(more: boolean) {
  const current = ++version
  const mention = mentionsMode.value
  loading.value = true
  error.value = false
  try {
    const response = mention
      ? await request.get('/desktop/mentions', { silent: true, params: { handled: handled.value === 'handled', groupId: groupId.value, before: more ? mentions.value[mentions.value.length - 1]?.messageId : undefined } })
      : await request.get('/desktop/reminders', { silent: true, params: { before: more ? reminders.value[reminders.value.length - 1]?.id : undefined } })
    if (current !== version) return
    const rows = response.data
    if (mention) mentions.value = more ? [...mentions.value, ...rows] : rows
    else reminders.value = more ? [...reminders.value, ...rows] : rows
    hasMore.value = rows.length === 30
  } catch { if (current === version) error.value = true }
  finally { if (current === version) loading.value = false }
}
async function locate(row: Source) {
  visible.value = false
  if (row.channelId) {
    await router.push({ name: 'Channels', query: { channel: row.channelId, message: row.messageId } })
    return
  }
  await navigateMessage(router, row.conversationId, row.messageId)
}
async function create() {
  if (!reminderSource.value || !due.value) return
  saving.value = true
  try {
    await request.post('/desktop/reminders', { ...reminderSource.value, dueAt: due.value.toISOString(), requestId: id })
    reminderSource.value = undefined
    await reload()
    ElMessage.success('已设定提醒')
  } catch { /* 请求层提示 */ }
  finally { saving.value = false }
}
async function change(row: Reminder, action: string, dueAt?: Date) {
  try { await request.patch('/desktop/reminders/' + row.id, { version: row.version, action, dueAt: dueAt?.toISOString() }) }
  finally { await reload() }
}
async function setHandled(messageIds: string[], handled: boolean) {
  await request.patch('/desktop/mentions', { messageIds, handled })
  await reload()
}
function refresh() { if (visible.value) void reload() }
wsClient.on('message_reminder', refresh)
wsClient.on('mention', refresh)
onUnmounted(() => { wsClient.off('message_reminder', refresh); wsClient.off('mention', refresh) })
</script>
<style scoped>
.inbox-controls { display:flex; flex-wrap:wrap; gap:8px; margin-bottom:12px }
.inbox-controls :deep(.el-select) { width:140px }
article { padding:10px 0; border-bottom:1px solid var(--border); overflow-wrap:anywhere }
article small { margin-left:8px; color:var(--text-secondary) }
article p { margin:4px 0 }
</style>

<template>
  <el-dialog v-model="open" title="广播计划" width="min(680px, 94vw)" append-to-body @open="load()">
    <el-button type="primary" :disabled="paused" @click="begin()">新建计划</el-button>
    <p v-if="error" role="status">计划加载失败 <el-button link @click="load()">重试</el-button></p>
    <p v-else-if="!rows.length && !loading" role="status">暂无广播计划</p>
    <ul v-loading="loading" class="plan-list">
      <li v-for="row in rows" :key="row.id">
        <div class="plan-header">
          <el-tag size="small">{{ labels[row.state] }}</el-tag>
          <time v-if="row.dueAt" :datetime="row.dueAt">{{ new Date(row.dueAt).toLocaleString() }}</time>
          <span v-if="row.creatorId !== viewer">创建人 {{ memberName(row.creatorId) }}</span>
        </div>
        <p class="plan-preview">{{ row.content }}</p>
        <p v-if="row.errorText" role="status">{{ row.errorText }}</p>
        <el-button v-if="row.messageId" link type="primary" @click="openResult(row.messageId)">查看已发广播</el-button>
        <template v-else>
          <el-button v-if="row.creatorId === viewer && !paused" link type="primary" @click="begin(row)">
            {{ ['FAILED', 'CANCELLED'].includes(row.state) ? '重新安排' : '编辑' }}
          </el-button>
          <el-button v-if="row.state !== 'CANCELLED' && (row.creatorId === viewer || owner)" link
            :loading="cancelling === row.id" @click="cancel(row)">取消计划</el-button>
        </template>
      </li>
    </ul>
    <el-button v-if="cursor" :loading="loading" @click="load(cursor)">加载更多</el-button>
    <el-button v-if="rows.some(row => row.state === 'SCHEDULED')" link @click="load()">刷新发送结果</el-button>
  </el-dialog>
  <el-dialog v-model="editorOpen" :title="editing ? '编辑广播计划' : '新建广播计划'" width="min(480px, 92vw)" append-to-body>
    <el-form label-position="top" @submit.prevent>
      <el-form-item label="消息格式">
        <el-radio-group v-model="contentType" aria-label="消息格式">
          <el-radio-button value="TEXT">文本</el-radio-button>
          <el-radio-button value="CODE">代码</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="广播内容">
        <el-input v-model="content" aria-label="广播内容" type="textarea" :rows="6" :maxlength="contentType === 'CODE' ? 8000 : 2000" show-word-limit />
      </el-form-item>
      <el-form-item label="发布时间">
        <el-date-picker v-model="dueAt" type="datetime" placeholder="选择发布时间" aria-label="发布时间" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="paused || !content.trim()" :loading="saving" @click="save(false)">存为草稿</el-button>
      <el-button type="primary" :disabled="paused || !content.trim() || !dueAt" :loading="saving" @click="save(true)">定时发布</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/utils/request'
import { desktopId } from '@/utils/desktop'
import { useChannelStore } from '@/stores/channel'

type Plan = {
  id: string
  creatorId: string
  content: string
  contentType: 'TEXT' | 'CODE'
  state: keyof typeof labels
  dueAt?: string
  messageId?: string
  errorText?: string
  version: number
}

const props = defineProps<{ channelId: number; paused: boolean; owner: boolean }>()
const emit = defineEmits<{ locate: [messageId: string] }>()
const open = defineModel<boolean>({ required: true })
const labels = { DRAFT: '草稿', SCHEDULED: '待发布', SENT: '已发布', FAILED: '未发布', CANCELLED: '已取消' }
const channelStore = useChannelStore()
const viewer = localStorage.getItem('userId')
const rows = ref<Plan[]>([])
const cursor = ref<string>()
const loading = ref(false)
const error = ref(false)
const editorOpen = ref(false)
const editing = ref<Plan>()
const contentType = ref<Plan['contentType']>('TEXT')
const content = ref('')
const dueAt = ref<Date>()
const saving = ref(false)
const cancelling = ref<string>()
let requestId = ''
let sequence = 0

function address(id?: string) {
  return `/channel/${props.channelId}/broadcast-plans${id ? '/' + id : ''}`
}

function memberName(id: string) {
  const member = channelStore.members.find(row => String(row.userId) === id)
  return member?.nickname || member?.username || id
}

async function load(beforeId?: string) {
  const current = ++sequence
  loading.value = true
  error.value = false
  try {
    const { data } = await request.get(address(), { silent: true, params: { beforeId } })
    if (sequence !== current) return
    rows.value = beforeId ? rows.value.concat(data.items) : data.items
    cursor.value = data.nextCursor || undefined
  } catch {
    if (sequence === current) error.value = true
  } finally {
    if (sequence === current) loading.value = false
  }
}

function begin(row?: Plan) {
  editing.value = row
  requestId = desktopId()
  content.value = row?.content || ''
  contentType.value = row?.contentType || 'TEXT'
  dueAt.value = row?.dueAt && new Date(row.dueAt) > new Date() ? new Date(row.dueAt) : undefined
  editorOpen.value = true
}

async function save(schedule: boolean) {
  if (saving.value || !content.value.trim()) return
  if (schedule && (!dueAt.value || dueAt.value.getTime() <= Date.now())) {
    ElMessage.warning('发布时间必须晚于当前时间')
    return
  }
  const payload = { content: content.value, contentType: contentType.value, dueAt: schedule ? dueAt.value!.toISOString() : null }
  saving.value = true
  try {
    const row = editing.value
    if (row) await request.patch(address(row.id), { ...payload, action: 'SAVE', version: row.version })
    else await request.post(address(), { ...payload, requestId })
    editorOpen.value = false
    await load()
  } catch { await load() }
  finally { saving.value = false }
}

async function cancel(row: Plan) {
  if (cancelling.value) return
  cancelling.value = row.id
  try {
    await request.patch(address(row.id), { action: 'CANCEL', version: row.version })
  } catch { /* 请求层提示。 */ }
  finally {
    cancelling.value = undefined
    await load()
  }
}

function openResult(id: string) {
  open.value = false
  emit('locate', id)
}
</script>

<style scoped>
.plan-list { list-style: none; padding: 0; max-height: 54vh; overflow: auto; }
.plan-list li { padding: 10px 0; border-bottom: 1px solid var(--el-border-color-light); }
.plan-header { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.plan-preview { white-space: pre-wrap; overflow-wrap: anywhere; max-height: 6em; overflow: auto; }
</style>

<template>
  <el-dialog v-model="open" :title="admin ? '频道举报' : '我的举报'" width="min(660px, 94vw)" append-to-body @open="load()">
    <el-select v-if="admin" v-model="filter" aria-label="举报状态" @change="load()">
      <el-option label="全部状态" value="" />
      <el-option v-for="(label, value) in reportStatuses" :key="value" :label="label" :value="value" />
    </el-select>
    <p v-if="error" role="status">举报加载失败 <el-button link @click="load()">重试</el-button></p>
    <p v-else-if="!rows.length && !loading" role="status">暂无举报</p>
    <ul v-loading="loading" class="reports">
      <li v-for="row in rows" :key="row.id">
        <div class="report-header">
          <strong>{{ reasonLabel(row.reason) }}</strong>
          <el-tag size="small">{{ reportStatuses[row.status] }}</el-tag>
          <time>{{ formatTime(row.createdAt) }}</time>
        </div>
        <p>频道 {{ row.channelId }} <span v-if="row.messageId">· 消息 {{ row.messageId }}</span>
          <span v-if="admin"> · 举报人 {{ row.reporterId }}</span>
        </p>
        <p v-if="row.explanation" class="report-text">{{ row.explanation }}</p>
        <p v-if="row.resolution" class="report-text">{{ row.resolution }}</p>
        <template v-if="admin">
          <el-button link @click="openChannel(row.channelId)">查看频道处置</el-button>
          <el-button v-if="row.status === 'PENDING'" link type="primary" @click="beginReview(row)">记录处理结果</el-button>
        </template>
      </li>
    </ul>
    <el-button v-if="cursor" :loading="loading" @click="load(cursor)">加载更多</el-button>
  </el-dialog>
  <el-dialog v-if="admin" :model-value="Boolean(review)" title="记录举报结果" width="min(440px, 92vw)" append-to-body
    @update:model-value="(value: boolean) => { if (!value) review = undefined }">
    <el-radio-group v-model="status" aria-label="处理结果">
      <el-radio-button value="RESOLVED">已处理</el-radio-button>
      <el-radio-button value="DISMISSED">未采纳</el-radio-button>
    </el-radio-group>
    <el-input v-model="resolution" class="resolution" aria-label="给举报人的说明" placeholder="给举报人的说明" type="textarea"
      :rows="4" maxlength="500" show-word-limit />
    <template #footer>
      <el-button type="primary" :loading="saving" :disabled="!resolution.trim()" @click="resolve">保存结果</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import request from '@/utils/request'
import { reportReasons, reportStatuses, type ChannelReport } from '@/utils/channelReports'

const props = defineProps<{ admin?: boolean }>()
const emit = defineEmits<{ channel: [id: string] }>()
const open = defineModel<boolean>({ required: true })
const rows = ref<ChannelReport[]>([])
const filter = ref('PENDING')
const cursor = ref<string>()
const error = ref(false)
const loading = ref(false)
const review = ref<ChannelReport>()
const status = ref('RESOLVED')
const resolution = ref('')
const saving = ref(false)
let sequence = 0

const reasonLabel = (value: string) => reportReasons.find(row => row.value === value)?.label || value
const formatTime = (value: string) => new Date(value.endsWith('Z') ? value : value + 'Z').toLocaleString()

async function load(beforeId?: string) {
  const current = ++sequence
  loading.value = true
  error.value = false
  try {
    const endpoint = props.admin ? '/admin/channel-reports' : '/channel/reports/mine'
    const { data } = await request.get(endpoint, { silent: true, params: { beforeId, status: props.admin ? filter.value || undefined : undefined } })
    if (current !== sequence) return
    rows.value = beforeId ? rows.value.concat(data.items) : data.items
    cursor.value = data.nextCursor || undefined
  } catch {
    if (current === sequence) error.value = true
  } finally {
    if (current === sequence) loading.value = false
  }
}

function beginReview(report: ChannelReport) {
  review.value = report
  status.value = 'RESOLVED'
  resolution.value = ''
}

function openChannel(id: string) {
  open.value = false
  emit('channel', id)
}

async function resolve() {
  if (!review.value || saving.value || !resolution.value.trim()) return
  saving.value = true
  try {
    await request.put(`/admin/channel-reports/${review.value.id}`, { status: status.value, resolution: resolution.value.trim() })
    review.value = undefined
    await load()
  } catch { await load() }
  finally { saving.value = false }
}
</script>

<style scoped>
.reports { list-style: none; padding: 0; max-height: 50vh; overflow: auto; }
.reports li { padding: 10px 0; border-bottom: 1px solid var(--el-border-color-light); }
.report-header { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.report-header time { color: var(--el-text-color-secondary); }
.report-text { white-space: pre-wrap; overflow-wrap: anywhere; }
.resolution { margin-top: 10px; }
</style>

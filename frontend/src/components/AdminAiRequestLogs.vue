<template>
  <section class="admin-list" aria-label="AI 请求日志">
    <div class="admin-list-toolbar">
      <h3>AI 请求日志</h3>
    </div>
    <p class="admin-list-description log-intro">记录每次 AI 调用的模型、耗时、Token 与三段文本（系统提示词、用户输入、回复，各截断 4000 字），保留 30 天。</p>

    <form class="log-filters" @submit.prevent="search">
      <el-select v-model="filters.kind" aria-label="调用类型" placeholder="调用类型" clearable>
        <el-option v-for="(label, value) in kindLabels" :key="value" :label="label" :value="value" />
      </el-select>
      <el-select v-model="filters.status" aria-label="调用状态" placeholder="调用状态" clearable>
        <el-option v-for="(label, value) in statusLabels" :key="value" :label="label" :value="value" />
      </el-select>
      <el-select v-model="filters.provider" aria-label="模型提供商" placeholder="提供商" clearable>
        <el-option v-for="value in providers" :key="value" :label="value" :value="value" />
      </el-select>
      <el-input v-model="filters.userId" aria-label="用户 ID" placeholder="用户 ID" inputmode="numeric" clearable />
      <el-date-picker v-model="range" class="log-range" type="daterange" value-format="YYYY-MM-DD" format="YYYY-MM-DD"
        aria-label="时间范围" start-placeholder="开始日期" end-placeholder="结束日期" unlink-panels />
      <el-button type="primary" native-type="submit">查询</el-button>
      <el-button native-type="button" @click="reset">重置</el-button>
    </form>

    <div v-if="error" class="log-error" role="alert">
      {{ error }} <el-button link type="primary" @click="load(page)">重试</el-button>
    </div>
    <el-table v-else v-loading="loading" :data="rows" stripe row-key="id" :empty-text="hasFilters ? '没有匹配的请求日志' : '暂无请求日志'">
      <el-table-column label="时间" min-width="166">
        <template #default="{ row }">{{ row.createTime || '—' }}</template>
      </el-table-column>
      <el-table-column prop="userId" label="用户" width="92" />
      <el-table-column label="类型" width="112">
        <template #default="{ row }">{{ kindLabels[row.kind] || row.kind }}</template>
      </el-table-column>
      <el-table-column label="状态" width="96">
        <template #default="{ row }">
          <el-tag :type="statusTone(row.status)" size="small">{{ statusLabels[row.status] || row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="模型" min-width="150" show-overflow-tooltip>
        <template #default="{ row }">{{ row.provider || '—' }} / {{ row.model || '—' }}</template>
      </el-table-column>
      <el-table-column prop="totalTokens" label="Token" width="86" align="right" />
      <el-table-column prop="durationMs" label="耗时(ms)" width="98" align="right" />
      <el-table-column prop="historySize" label="历史" width="72" align="right" />
      <el-table-column label="用户输入" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">{{ preview(row.requestInput) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="84" align="right" class-name="table-actions">
        <template #default="{ row }"><el-button link type="primary" @click="openDetail(row)">查看</el-button></template>
      </el-table-column>
    </el-table>
    <el-pagination v-if="total > 0 && !error" :current-page="page" :page-size="size" :total="total"
      layout="total, prev, pager, next" aria-label="AI 请求日志分页" @current-change="load" />

    <el-dialog :model-value="Boolean(detail)" title="AI 请求详情" width="min(760px, 94vw)" @update:model-value="closeDetail">
      <template v-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="时间">{{ detail.createTime || '—' }}</el-descriptions-item>
          <el-descriptions-item label="用户 ID">{{ detail.userId }}</el-descriptions-item>
          <el-descriptions-item label="调用类型">{{ kindLabels[detail.kind] || detail.kind }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ statusLabels[detail.status] || detail.status }}</el-descriptions-item>
          <el-descriptions-item label="提供商">{{ detail.provider || '—' }}</el-descriptions-item>
          <el-descriptions-item label="模型">{{ detail.model || '—' }}</el-descriptions-item>
          <el-descriptions-item label="模型配置 ID">{{ detail.configId ?? '—' }}</el-descriptions-item>
          <el-descriptions-item label="调用范围">{{ detail.inputScope || '—' }}</el-descriptions-item>
          <el-descriptions-item label="触发消息 ID">{{ detail.sourceMessageId ?? '—' }}</el-descriptions-item>
          <el-descriptions-item label="历史条数">{{ detail.historySize }}</el-descriptions-item>
          <el-descriptions-item label="Token">{{ detail.totalTokens }}</el-descriptions-item>
          <el-descriptions-item label="耗时">{{ detail.durationMs }} ms</el-descriptions-item>
        </el-descriptions>
        <p v-if="detail.error" class="log-detail-error" role="alert">失败原因：{{ detail.error }}</p>
        <div class="log-detail-block">
          <h4>系统提示词（{{ (detail.systemPrompt || '').length }} 字）</h4>
          <pre>{{ detail.systemPrompt || '（无）' }}</pre>
        </div>
        <div class="log-detail-block">
          <h4>用户输入（{{ (detail.requestInput || '').length }} 字）</h4>
          <pre>{{ detail.requestInput || '（无）' }}</pre>
        </div>
        <div class="log-detail-block">
          <h4>模型回复（{{ (detail.reply || '').length }} 字）</h4>
          <pre>{{ detail.reply || '（无）' }}</pre>
        </div>
      </template>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { adminApi, type AiRequestLogRow } from '@/api/admin'

const kindLabels: Record<string, string> = {
  PRIVATE_CHAT: '私聊回复',
  GROUP_CHAT: '群聊回复',
  CHANNEL_DISCUSSION: '频道讨论',
  REGENERATE: '重新生成',
  SUMMARY: '群聊小结',
  CONFIG_TEST: '配置测试'
}
const statusLabels: Record<string, string> = {
  COMPLETED: '成功',
  FAILED: '失败',
  TIMED_OUT: '超时',
  STOPPED: '已停止'
}
const providers = ['MINIMAX', 'GLM', 'DEEPSEEK', 'CUSTOM']
const size = 20

const filters = reactive({ kind: '', status: '', provider: '', userId: '' })
const range = ref<[string, string] | null>(null)
const rows = ref<AiRequestLogRow[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const error = ref('')
const detail = ref<AiRequestLogRow | null>(null)
const applied = ref<Record<string, string | number | undefined>>({})
let sequence = 0

const hasFilters = computed(() => Object.values(applied.value).some(value => value !== undefined && value !== ''))

function statusTone(status: string) {
  if (status === 'COMPLETED') return 'success'
  if (status === 'FAILED') return 'danger'
  if (status === 'TIMED_OUT') return 'warning'
  return 'info'
}

function preview(text?: string | null) {
  if (!text) return '—'
  return text.length > 80 ? `${text.slice(0, 80)}…` : text
}

function currentQuery(): Record<string, string | number | undefined> {
  const userId = filters.userId.trim()
  return {
    kind: filters.kind || undefined,
    status: filters.status || undefined,
    provider: filters.provider || undefined,
    userId: userId || undefined,
    from: range.value?.[0] || undefined,
    to: range.value?.[1] || undefined
  }
}

function search() {
  const query = currentQuery()
  if (query.userId && !/^\d+$/.test(String(query.userId))) {
    error.value = '用户 ID 应为数字'
    return
  }
  applied.value = query
  void load(1)
}

function reset() {
  filters.kind = ''
  filters.status = ''
  filters.provider = ''
  filters.userId = ''
  range.value = null
  applied.value = {}
  void load(1)
}

async function load(target: number) {
  const requestId = ++sequence
  page.value = target
  loading.value = true
  error.value = ''
  try {
    const res = await adminApi.aiRequestLogs({ ...applied.value, page: target, size })
    if (requestId !== sequence) return
    rows.value = res.data?.items || []
    total.value = res.data?.total || 0
  } catch (failure: any) {
    if (requestId !== sequence) return
    rows.value = []
    total.value = 0
    error.value = failure?.msg || 'AI 请求日志加载失败'
  } finally {
    if (requestId === sequence) loading.value = false
  }
}

function openDetail(row: AiRequestLogRow) {
  detail.value = row
}

function closeDetail(value: boolean) {
  if (!value) detail.value = null
}

onMounted(() => load(1))
</script>

<style scoped>
.log-filters {
  display: grid;
  grid-template-columns: repeat(3, minmax(110px, 150px)) minmax(100px, 130px) minmax(210px, 260px) auto auto;
  gap: 8px;
  margin-bottom: 12px;
}
.log-filters .el-button { margin: 0; }
.log-range { width: 100%; }
.log-intro { margin: -8px 0 12px; }
.log-error { padding: 12px 0; }
.log-detail-error { margin: 12px 0 0; color: #B91C1C; font-size: 13px; overflow-wrap: anywhere; }
.log-detail-block { margin-top: 16px; }
.log-detail-block h4 { margin-bottom: 6px; font-size: 13px; font-weight: 600; color: var(--text-secondary); }
.log-detail-block pre {
  max-height: 220px;
  overflow: auto;
  margin: 0;
  padding: 10px 12px;
  background: var(--surface-2);
  border: 1px solid var(--border);
  border-radius: 8px;
  font-family: inherit;
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.el-pagination { justify-content: flex-end; margin-top: 12px; }
@media (max-width: 1000px) {
  .log-filters { grid-template-columns: repeat(auto-fit, minmax(120px, 1fr)); }
}
</style>

<template>
  <div class="admin-list-stack">
    <AdminCredits v-if="growth" />
    <AdminRewardPolicies v-if="growth" />
    <AdminGrowthRecovery v-if="growth" />
    <section v-else-if="growth === false" class="admin-list" aria-labelledby="quota-heading">
      <div class="admin-list-toolbar">
        <h3 id="quota-heading">额度设置</h3>
        <p class="admin-list-description">未单独设置的用户使用系统默认额度。</p>
      </div>
      <el-form class="quota-form" label-position="top" :disabled="saving || loading" @submit.prevent>
        <el-form-item label="用户" class="quota-user">
          <el-select-v2
            v-model="userId"
            :options="quotaUserOptions"
            :filter-method="(query: string) => quotaUserQuery = query"
            :loading="usersLoading"
            :no-data-text="quotaUserQuery ? '未找到匹配的用户' : '暂无用户'"
            loading-text="正在加载用户"
            placeholder="搜索用户名、昵称、手机号或 ID"
            filterable
            clearable
          />
        </el-form-item>
        <el-form-item label="每日次数" class="quota-limit">
          <el-input-number v-model="limit" :disabled="quotaLoading" :min="0" :max="100000" :precision="0" controls-position="right" :placeholder="quotaLoading ? '加载中' : '输入次数'" />
        </el-form-item>
        <el-button type="primary" :disabled="!canSave" :loading="saving" @click="save">保存额度</el-button>
      </el-form>
    </section>

    <section class="admin-list" aria-labelledby="usage-heading">
      <div class="admin-list-toolbar">
        <h3 id="usage-heading">AI 调用统计</h3>
        <p class="admin-list-description">可查询最近 90 天的用量记录，按北京时间汇总。Token 按模型服务商返回的数据统计。</p>
      </div>
      <el-form class="usage-filters" label-position="top" :disabled="loading || saving" @submit.prevent="applyFilters">
        <el-form-item label="统计用户" class="quota-user">
          <el-select-v2
            v-model="reportUserId"
            :options="reportUserOptions"
            :filter-method="(query: string) => reportUserQuery = query"
            :loading="usersLoading"
            :no-data-text="reportUserQuery ? '未找到匹配的用户' : '暂无用户'"
            loading-text="正在加载用户"
            placeholder="全部用户，可输入搜索"
            filterable
            clearable
          />
        </el-form-item>
        <el-form-item label="开始日期" class="usage-date">
          <el-date-picker v-model="from" aria-label="开始日期" type="date" format="YYYY-MM-DD" value-format="YYYY-MM-DD" :clearable="false" :disabled-date="isOutsideReportRange" />
        </el-form-item>
        <el-form-item label="结束日期" class="usage-date">
          <el-date-picker v-model="to" aria-label="结束日期" type="date" format="YYYY-MM-DD" value-format="YYYY-MM-DD" :clearable="false" :disabled-date="isOutsideReportRange" />
        </el-form-item>
        <el-form-item label="统计维度">
          <el-radio-group v-model="groupBy">
            <el-radio-button value="user">按用户</el-radio-button>
            <el-radio-button value="day">按日</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-button type="primary" native-type="submit" :loading="loading" :disabled="!canQuery">查询</el-button>
      </el-form>
      <p v-if="!canQuery" class="usage-result admin-list-description" role="status">请选择最近 90 天内的有效日期范围，开始日期不能晚于结束日期。</p>
      <p v-else-if="appliedReport" class="usage-result admin-list-description" role="status">
        {{ appliedReport.from }}{{ appliedReport.from === appliedReport.to ? '' : ` 至 ${appliedReport.to}` }}
        · {{ appliedReport.userId == null ? '全部用户' : userLabel(appliedReport.userId) }}
      </p>
      <el-table :key="appliedReport?.groupBy" class="admin-list-table" :data="rows" v-loading="loading" stripe scrollbar-always-on :empty-text="reportFailed ? '统计加载失败，请重试' : '所选范围暂无用量记录'">
        <el-table-column v-if="appliedReport?.groupBy === 'day'" prop="date" label="日期" min-width="130" />
        <el-table-column v-else label="用户" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">
            {{ userLabel(row.userId) }}
          </template>
        </el-table-column>
        <el-table-column prop="requests" label="调用" min-width="70" align="right" />
        <el-table-column prop="success" label="成功" min-width="70" align="right" />
        <el-table-column prop="failures" label="失败" min-width="70" align="right" />
        <el-table-column prop="tokens" label="Token" min-width="90" align="right" />
        <el-table-column prop="millis" label="总耗时（毫秒）" min-width="128" align="right" />
        <el-table-column v-if="growth === false && appliedReport?.groupBy !== 'day'" prop="limit" label="当前每日额度" min-width="108" align="right" />
      </el-table>
    </section>
  </div>
</template>

<script setup lang="ts">
import AdminCredits from './AdminCredits.vue'
import AdminGrowthRecovery from './AdminGrowthRecovery.vue'
import AdminRewardPolicies from './AdminRewardPolicies.vue'
import { growthApi } from '@/api/growth'
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import dayjs from 'dayjs'
import utc from 'dayjs/plugin/utc'
import { adminApi } from '@/api/admin'
import type { User } from '@/types'
import request from '@/utils/request'

interface UsageRow {
  userId?: number
  date?: string
  requests: number
  success: number
  failures: number
  tokens: number
  millis: number
  limit?: number
}

type UsageGroup = 'user' | 'day'
interface UsageQuery {
  from: string
  to: string
  userId?: number
  groupBy: UsageGroup
}

dayjs.extend(utc)
const growth = ref<boolean>()
onMounted(async () => {
  try { growth.value = (await growthApi.available()).data === true } catch { growth.value = false }
})

const dateFormat = 'YYYY-MM-DD'
const retentionDays = 90
const todayInBeijing = () => dayjs().utcOffset(480)
const today = todayInBeijing().format(dateFormat)
const from = ref(today)
const to = ref(today)
const groupBy = ref<UsageGroup>('user')
const appliedReport = ref<UsageQuery>()
const reportFailed = ref(false)
const reportUserId = ref<number>()
const reportUserQuery = ref('')

const loading = ref(false)
const saving = ref(false)
const rows = ref<UsageRow[]>([])
const users = ref<User[]>([])
const usersLoading = ref(false)
const quotaUserQuery = ref('')
const userId = ref<number>()
const limit = ref<number>()
const quotaLoading = ref(false)

const userOptions = computed(() => new Map(users.value.map(user => {
  const name = user.nickname && user.nickname !== user.username ? `${user.nickname}（${user.username}）` : user.username
  return [user.id, {
    value: user.id,
    label: `${name} · #${user.id}`,
    keywords: [user.username, user.nickname, user.phone, String(user.id)].map(value => value?.toLowerCase() || '')
  }]
})))

function matchingUsers(query: string) {
  const term = query.trim().toLowerCase()
  const options = [...userOptions.value.values()]
  return term ? options.filter(option => option.keywords.some(value => value.includes(term))) : options
}

const quotaUserOptions = computed(() => matchingUsers(quotaUserQuery.value))
const reportUserOptions = computed(() => matchingUsers(reportUserQuery.value))
const canSave = computed(() => userId.value != null && limit.value != null && !saving.value && !loading.value && !quotaLoading.value)
const canQuery = computed(() => Boolean(from.value && to.value && from.value <= to.value && isReportDate(from.value) && isReportDate(to.value)))

function userLabel(id: number) {
  return userOptions.value.get(id)?.label ?? `用户 #${id}`
}

function isReportDate(value: string) {
  const now = todayInBeijing()
  return value >= now.subtract(retentionDays - 1, 'day').format(dateFormat) && value <= now.format(dateFormat)
}

function isOutsideReportRange(date: Date) {
  return !isReportDate(dayjs(date).format(dateFormat))
}

watch(userId, async (id, _, onCleanup) => {
  limit.value = undefined
  quotaLoading.value = id != null
  if (id == null) return
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  try {
    const res = await request.get<number>(`/admin/ai-quota/${id}`, { signal: controller.signal })
    if (!controller.signal.aborted) limit.value = res.data
  } catch {
    // The request interceptor displays errors and ignores canceled requests.
  } finally {
    if (!controller.signal.aborted) quotaLoading.value = false
  }
})

async function loadUsers() {
  usersLoading.value = true
  try {
    const res = await adminApi.users()
    users.value = res.data || []
  } finally {
    usersLoading.value = false
  }
}

async function applyFilters() {
  if (loading.value || saving.value || !canQuery.value) return
  const query = { from: from.value, to: to.value, userId: reportUserId.value, groupBy: groupBy.value }
  loading.value = true
  reportFailed.value = false
  try {
    const res = await request.get<UsageRow[]>('/admin/ai-usage', { params: query })
    rows.value = res.data || []
  } catch {
    rows.value = []
    reportFailed.value = true
  } finally {
    appliedReport.value = query
    loading.value = false
  }
}

async function save() {
  if (!canSave.value) return
  saving.value = true
  try {
    const savedLimit = limit.value
    await request.put(`/admin/ai-quota/${userId.value}`, { limit: savedLimit })
    if (appliedReport.value?.groupBy === 'user') {
      const row = rows.value.find(row => row.userId === userId.value)
      if (row) row.limit = savedLimit
    }
    ElMessage.success('已保存')
  } finally {
    saving.value = false
  }
}

onMounted(() => Promise.all([applyFilters(), loadUsers()]))
</script>

<style scoped>
.quota-form,
.usage-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: 12px;
}

.quota-form .el-form-item,
.usage-filters .el-form-item { margin-bottom: 0; }
.quota-user { width: min(100%, 300px); }
.quota-limit { width: 140px; }
.usage-date { width: clamp(min(100%, 120px), calc((100% - 12px) / 2), 144px); }
.quota-user .el-select-v2,
.quota-limit .el-input-number,
.usage-date :deep(.el-date-editor) { width: 100%; }
.usage-result { margin: 12px 0 8px; }
</style>

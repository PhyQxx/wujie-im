<template>
  <div class="admin-list-stack">
    <AdminCredits v-if="growth" />
    <AdminRewardPolicies v-if="growth" />
    <AdminGrowthRecovery v-if="growth" />
    <section v-else-if="growth === false" class="admin-list" aria-labelledby="quota-heading">
      <div class="admin-list-toolbar admin-list-toolbar-stack">
        <h3 id="quota-heading">额度设置</h3>
        <p class="admin-list-description">未单独设置的用户使用系统默认额度。</p>
      </div>
      <form class="usage-filters" @submit.prevent>
        <el-select-v2
          v-model="userId"
          class="filter-user"
          :options="quotaUserOptions"
          :filter-method="(query: string) => quotaUserQuery = query"
          :loading="usersLoading"
          :no-data-text="quotaUserQuery ? '未找到匹配的用户' : '暂无用户'"
          loading-text="正在加载用户"
          placeholder="搜索用户名、昵称、手机号或 ID"
          filterable
          clearable
          :disabled="saving || loading"
        />
        <el-input-number
          v-model="limit"
          class="filter-limit"
          :disabled="quotaLoading"
          :min="0"
          :max="100000"
          :precision="0"
          controls-position="right"
          :placeholder="quotaLoading ? '加载中' : '每日次数'"
        />
        <el-button type="primary" :loading="saving" @click="save">保存额度</el-button>
      </form>
    </section>

    <section class="admin-list" aria-labelledby="usage-heading">
      <div class="admin-list-toolbar admin-list-toolbar-stack">
        <h3 id="usage-heading">AI 调用统计</h3>
        <p class="admin-list-description">可查询最近 90 天的用量记录，按北京时间汇总。Token 按模型服务商返回的数据统计。</p>
      </div>
      <form class="usage-filters" @submit.prevent="applyFilters">
        <el-select-v2
          v-model="reportUserId"
          class="filter-user"
          :options="reportUserOptions"
          :filter-method="(query: string) => reportUserQuery = query"
          :loading="usersLoading"
          :no-data-text="reportUserQuery ? '未找到匹配的用户' : '暂无用户'"
          loading-text="正在加载用户"
          placeholder="全部用户，可输入搜索"
          filterable
          clearable
          :disabled="loading || saving"
        />
        <el-date-picker
          v-model="range"
          class="filter-range"
          type="daterange"
          value-format="YYYY-MM-DD"
          format="YYYY-MM-DD"
          :clearable="false"
          :disabled-date="isOutsideReportRange"
          :disabled="loading || saving"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
          unlink-panels
        />
        <el-radio-group v-model="groupBy" :disabled="loading || saving">
          <el-radio-button value="user">按用户</el-radio-button>
          <el-radio-button value="day">按日</el-radio-button>
        </el-radio-group>
        <el-button type="primary" native-type="submit" :loading="loading" :disabled="!canQuery">查询</el-button>
      </form>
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
const range = ref<[string, string]>([today, today])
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
const canQuery = computed(() => {
  const [start, end] = range.value
  return Boolean(start && end && start <= end && isReportDate(start) && isReportDate(end))
})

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
  const [start, end] = range.value
  const query = { from: start, to: end, userId: reportUserId.value, groupBy: groupBy.value }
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
  if (saving.value || loading.value || quotaLoading.value) return
  if (userId.value == null) { ElMessage.warning('请选择用户'); return }
  if (limit.value == null) { ElMessage.warning('请填写每日次数'); return }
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
.usage-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.usage-filters .el-button { margin: 0; }
.filter-user { width: min(100%, 260px); }
.usage-filters :deep(.filter-range) { flex: 0 0 auto; width: min(100%, 250px); }
.filter-limit { flex: 0 0 auto; width: 150px; }
.usage-result { margin: 12px 0 8px; }
</style>

<template>
  <section class="admin-list" aria-labelledby="registration-heading">
    <div class="admin-list-toolbar"><h3 id="registration-heading">注册与邀请记录</h3></div>
    <el-form inline label-position="top" @submit.prevent="load(true)">
      <el-form-item label="用户或邀请人"><el-input v-model="filters.keyword" placeholder="用户名或昵称" clearable /></el-form-item>
      <el-form-item label="邀请人 ID"><el-input v-model="filters.inviterUserId" inputmode="numeric" clearable /></el-form-item>
      <el-form-item label="注册来源">
        <el-select v-model="filters.source" clearable style="width: 145px">
          <el-option v-for="(label, key) in sources" :key="key" :value="key" :label="label" />
        </el-select>
      </el-form-item>
      <el-form-item label="注册方式">
        <el-select v-model="filters.method" clearable style="width: 130px">
          <el-option value="LOCAL" label="本地注册" /><el-option value="PNKX_SSO" label="pnkx 登录" />
        </el-select>
      </el-form-item>
      <el-form-item label="奖励状态">
        <el-select v-model="filters.rewardStatus" clearable style="width: 175px">
          <el-option v-for="(label, key) in rewardStates" :key="key" :value="key" :label="label" />
        </el-select>
      </el-form-item>
      <el-form-item label="开始日期"><el-date-picker v-model="filters.from" type="date" value-format="YYYY-MM-DD" /></el-form-item>
      <el-form-item label="截止日期（不含）"><el-date-picker v-model="filters.until" type="date" value-format="YYYY-MM-DD" /></el-form-item>
      <el-button native-type="submit" type="primary" :loading="loading">查询</el-button>
    </el-form>
    <el-table v-loading="loading" :data="rows" empty-text="暂无匹配的注册记录">
      <el-table-column label="账号" min-width="160">
        <template #default="{ row }">{{ row.nickname || row.username }} <small v-if="row.deleted">已删除</small></template>
      </el-table-column>
      <el-table-column label="注册来源" min-width="115"><template #default="{ row }">{{ sources[row.source] }}</template></el-table-column>
      <el-table-column label="邀请人" min-width="150">
        <template #default="{ row }">{{ row.inviterUsername || row.inviterUserId || '—' }}</template>
      </el-table-column>
      <el-table-column label="注册时间" min-width="160"><template #default="{ row }">{{ growthTime(row.registeredAt) }}</template></el-table-column>
      <el-table-column label="奖励状态" min-width="160">
        <template #default="{ row }">{{ rewardStates[row.status] || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="148"><template #default="{ row }">
        <el-button link type="primary" @click="details(row.userId)">详情</el-button>
        <el-button link type="primary" @click="filterInviter(row.userId)">受邀账号</el-button>
      </template></el-table-column>
    </el-table>
    <el-button v-if="cursor" class="growth-more" :loading="loading" @click="load(false)">加载更多</el-button>
  </section>
  <el-dialog v-model="showDetail" title="注册与邀请详情" width="min(630px, 95vw)">
    <el-descriptions v-if="detail" :column="1" border>
      <el-descriptions-item label="账号">{{ detail.username }} · {{ detail.userId }}</el-descriptions-item>
      <el-descriptions-item label="注册方式">{{ methods[detail.method] || '—' }}</el-descriptions-item>
      <el-descriptions-item label="注册来源">{{ sources[detail.source] }}</el-descriptions-item>
      <el-descriptions-item label="邀请人">{{ detail.inviterUsername || '—' }} {{ detail.inviterUserId || '' }}</el-descriptions-item>
      <el-descriptions-item label="注册时间">{{ growthTime(detail.registeredAt) }}</el-descriptions-item>
      <el-descriptions-item label="验证方式及时间">{{ channels[detail.verifiedChannel] || '—' }} · {{ growthTime(detail.verifiedAt) }}</el-descriptions-item>
      <el-descriptions-item label="首次有效 AI 私聊">{{ growthTime(detail.firstValidAiAt) }}</el-descriptions-item>
      <el-descriptions-item label="发奖状态">{{ rewardStates[detail.status] || '—' }}</el-descriptions-item>
      <el-descriptions-item label="奖励归属周">{{ detail.rewardWeek || '—' }}</el-descriptions-item>
      <el-descriptions-item label="到账">{{ detail.rewardAmount || '—' }} · {{ growthTime(detail.rewardedAt) }}</el-descriptions-item>
      <el-descriptions-item label="流水 ID">{{ detail.rewardLedgerId || '—' }}</el-descriptions-item>
    </el-descriptions>
    <template #footer>
      <router-link v-if="detail" :to="{ name: 'AdminAiCredits', query: { userId: detail.userId } }">查看 AI 余额</router-link>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { growthApi, growthTime, rewardStates } from '@/api/growth'
import '@/styles/growth.css'

const sources: Record<string, string> = { DIRECT: '直接注册', INVITE: '邀请注册', LEGACY_UNKNOWN: '历史来源未知' }
const methods: Record<string, string> = { LOCAL: '本地注册', PNKX_SSO: 'pnkx 登录' }
const channels: Record<string, string> = { EMAIL: '邮箱', SMS: '手机号' }
type Registration = Record<string, string> & { deleted: boolean }
const rows = ref<Registration[]>([])
const detail = ref<Registration>()
const showDetail = ref(false)
const cursor = ref<string | null>(null)
const loading = ref(false)
const filters = reactive({ keyword: '', inviterUserId: '', source: '', method: '', rewardStatus: '', from: '', until: '' })
const route = useRoute()
let applied: Record<string, string> = {}

async function load(reset: boolean) {
  if (loading.value) return
  if (reset) applied = Object.fromEntries(Object.entries(filters).filter(([, value]) => value))
  loading.value = true
  try {
    const response = await growthApi.registrations({ ...applied, cursor: reset ? null : cursor.value })
    rows.value = reset ? response.data.items : [...rows.value, ...response.data.items]
    cursor.value = response.data.nextCursor
  } catch { /* 请求层展示反馈 */ }
  finally { loading.value = false }
}

async function details(id: string) {
  try { detail.value = (await growthApi.registration(id)).data; showDetail.value = true }
  catch { /* 请求层展示反馈 */ }
}

function filterInviter(id: string) {
  Object.assign(filters, { keyword: '', inviterUserId: id, source: '', method: '', rewardStatus: '', from: '', until: '' })
  void load(true)
}

watch(() => route.query.userId, id => { if (typeof id === 'string') void details(id) })
onMounted(() => {
  void load(true)
  if (typeof route.query.userId === 'string') void details(route.query.userId)
})
</script>

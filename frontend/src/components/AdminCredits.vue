<template>
  <section class="admin-list" aria-labelledby="balance-heading">
    <div class="admin-list-toolbar"><h3 id="balance-heading">用户 AI 余额与明细</h3></div>
    <form class="credit-filters" @submit.prevent="load(true)">
      <el-input v-model="userId" class="filter-id" inputmode="numeric" placeholder="用户 ID" clearable />
      <el-select v-model="filters.type" class="filter-type" placeholder="来源" clearable>
        <el-option v-for="(label, key) in creditNames" :key="key" :label="label" :value="key" />
      </el-select>
      <el-date-picker v-model="filters.from" class="filter-date" type="date" value-format="YYYY-MM-DD" placeholder="开始日期" />
      <el-date-picker v-model="filters.until" class="filter-date" type="date" value-format="YYYY-MM-DD" placeholder="截止日期（不含）" />
      <el-button type="primary" native-type="submit" :loading="loading">查询</el-button>
    </form>
    <p v-if="activeUser">用户 {{ activeUser }} 当前余额 <strong>{{ balance }} 次</strong></p>
    <el-form v-if="activeUser" inline label-position="top" @submit.prevent="adjust">
      <el-form-item label="调整次数"><el-input-number v-model="delta" :min="-100000" :max="100000" :precision="0" /></el-form-item>
      <el-form-item label="调整原因"><el-input v-model="reason" maxlength="256" /></el-form-item>
      <el-button native-type="submit" :disabled="!delta || !reason.trim() || loading" :loading="saving">提交调整</el-button>
    </el-form>
    <CreditLedgerTable v-if="activeUser" :items="rows" admin />
    <el-button v-if="cursor" class="growth-more" :loading="loading" @click="load(false)">加载更多</el-button>
  </section>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { actionId, creditNames, growthApi, type LedgerEntry } from '@/api/growth'
import CreditLedgerTable from './CreditLedgerTable.vue'
import '@/styles/growth.css'

const route = useRoute()
const userId = ref(typeof route.query.userId === 'string' ? route.query.userId : '')
const activeUser = ref('')
const balance = ref('')
const rows = ref<LedgerEntry[]>([])
const cursor = ref<string | null>(null)
const filters = reactive({ type: '', from: '', until: '' })
const delta = ref<number>(0)
const reason = ref('')
const loading = ref(false)
const saving = ref(false)
let applied: Record<string, string> = {}
let retry: { key: string; fingerprint: string } | undefined

async function load(reset: boolean) {
  if (loading.value) return
  const target = reset ? userId.value.trim() : activeUser.value
  if (!/^\d+$/.test(target)) {
    if (reset) ElMessage.warning('请输入用户 ID')
    return
  }
  if (reset) {
    applied = Object.fromEntries(Object.entries(filters).filter(([, value]) => value))
    activeUser.value = ''
    cursor.value = null
  }
  loading.value = true
  try {
    const { data } = await growthApi.adminCredits(target, { ...applied, cursor: reset ? null : cursor.value })
    activeUser.value = target
    balance.value = data.balance
    rows.value = reset ? data.ledger.items : [...rows.value, ...data.ledger.items]
    cursor.value = data.ledger.nextCursor
  } catch { /* 请求层展示反馈 */ }
  finally { loading.value = false }
}

async function adjust() {
  if (!activeUser.value || !delta.value || !reason.value.trim() || saving.value) return
  const target = activeUser.value
  const amount = delta.value
  const memo = reason.value.trim()
  const fingerprint = JSON.stringify([target, amount, memo])
  if (retry?.fingerprint !== fingerprint) {
    try { await ElMessageBox.confirm(`为用户 ${target} 调整 ${amount} 次额度？`, '确认余额调整') }
    catch { return }
    retry = { key: actionId(), fingerprint }
  }
  saving.value = true
  try {
    await growthApi.adjust(target, retry.key, amount, memo)
    retry = undefined
    userId.value = target
    delta.value = 0
    reason.value = ''
    ElMessage.success('余额已调整')
    await load(true)
  } catch { /* 请求层展示反馈 */ }
  finally { saving.value = false }
}

watch(() => route.query.userId, id => { if (typeof id === 'string') { userId.value = id; void load(true) } })
onMounted(() => { if (userId.value) void load(true) })
</script>

<style scoped>
.credit-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.credit-filters .el-button { margin: 0; }
.filter-id { width: 130px; }
.filter-type { width: 150px; }
.filter-date { width: 170px; }
</style>

<template>
  <div class="growth-panel" :aria-busy="loading">
    <header class="growth-header">
      <h3>AI 额度</h3>
      <el-button :loading="loading" @click="refresh(true)">刷新</el-button>
    </header>
    <el-alert v-if="failed" title="额度加载失败，请刷新重试" type="error" :closable="false" show-icon />
    <template v-if="overview">
      <section aria-label="当前余额" class="growth-card growth-balance">
        <span>可用余额</span>
        <strong>{{ overview.balance }} <small>次</small></strong>
      </section>
      <section class="growth-card growth-action">
        <div><h4>每日签到</h4><p>签到获得 {{ overview.checkin.credit }} 次，按北京时间每天刷新。</p></div>
        <el-button type="primary" :disabled="overview.checkin.done || !!busy" :loading="busy === 'checkin'" @click="sign">
          {{ overview.checkin.done ? '今日已签到' : '立即签到' }}
        </el-button>
      </section>
      <section v-for="task in overview.tasks" :key="task.key" class="growth-card growth-action">
        <div>
          <h4>{{ task.key === 'DAILY_AI_CHAT' ? '每日 AI 对话' : '每周签到' }}</h4>
          <p>{{ task.key === 'DAILY_AI_CHAT' ? '完成有效 AI 私聊' : '签到天数' }} {{ task.progress }} / {{ task.target }} · 奖励 {{ task.credit }} 次</p>
          <p>领取截止 {{ growthTime(task.endsAt) }}</p>
        </div>
        <el-button :type="task.state === 'CLAIMABLE' ? 'primary' : undefined"
          :disabled="task.state !== 'CLAIMABLE' || !!busy" :loading="busy === task.key" @click="claim(task)">
          {{ task.state === 'CLAIMED' ? '已领取' : task.state === 'CLAIMABLE' ? '领取奖励' : '待完成' }}
        </el-button>
      </section>
    </template>
    <section aria-label="额度明细" class="growth-card">
      <h4>额度明细</h4>
      <CreditLedgerTable :items="entries" />
      <el-button v-if="cursor" class="growth-more" :loading="loading" @click="loadLedger(false)">加载更多</el-button>
    </section>
  </div>
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { growthApi, growthTime, notifyCreditsChanged, type CreditOverview, type LedgerEntry, type Task } from '@/api/growth'
import CreditLedgerTable from './CreditLedgerTable.vue'
import '@/styles/growth.css'

const overview = ref<CreditOverview>()
const entries = ref<LedgerEntry[]>([])
const cursor = ref<string | null>(null)
const loading = ref(false)
const failed = ref(false)
const busy = ref('')
let periodTimer: number | undefined

async function refresh(withLedger = false) {
  if (loading.value) return
  loading.value = true
  try {
    const response = await growthApi.overview()
    overview.value = response.data
    const snapshot = overview.value
    window.clearTimeout(periodTimer)
    if (snapshot) {
      const delay = Date.parse(snapshot.checkin.endsAt) - Date.parse(snapshot.serverTime)
      if (delay > 0) periodTimer = window.setTimeout(() => void refresh(), delay + 200)
    }
    if (withLedger) await loadLedger(true)
    failed.value = false
  } catch { failed.value = true }
  finally { loading.value = false }
}

async function loadLedger(reset: boolean) {
  const response = await growthApi.ledger(reset ? null : cursor.value)
  entries.value = reset ? response.data.items : [...entries.value, ...response.data.items]
  cursor.value = response.data.nextCursor
}

async function sign() {
  if (!overview.value || busy.value) return
  busy.value = 'checkin'
  try {
    const response = await growthApi.checkin(overview.value.checkin.signDate)
    ElMessage.success(`签到到账 ${response.data.credited} 次`)
  } catch { /* 请求层展示反馈 */ }
  finally { busy.value = ''; notifyCreditsChanged(); await refresh(true) }
}

async function claim(task: Task) {
  if (busy.value) return
  busy.value = task.key
  try {
    const response = await growthApi.claim(task)
    ElMessage.success(`奖励到账 ${response.data.credited} 次`)
  } catch { /* 请求层展示反馈 */ }
  finally { busy.value = ''; notifyCreditsChanged(); await refresh(true) }
}

function onFocus() { void refresh(true) }
onMounted(() => { void refresh(true); window.addEventListener('focus', onFocus) })
onUnmounted(() => { window.clearTimeout(periodTimer); window.removeEventListener('focus', onFocus) })
</script>

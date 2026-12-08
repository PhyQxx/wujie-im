<template>
  <div v-if="overview" class="credits-entry" aria-label="成长入口">
    <router-link
      class="credits-item"
      :class="{ cta: !overview.checkin.done }"
      :to="creditsTarget"
      :title="checkinTitle"
      :aria-label="checkinTitle"
      data-test="entry-checkin"
    >
      <span class="credits-item-icon"><AppIcon name="checkin" :size="20" /></span>
      <span class="credits-item-label">每日签到</span>
      <span v-if="overview.checkin.done" class="credits-item-state">已签到</span>
      <span v-else class="credits-item-state pill">+{{ overview.checkin.credit }}</span>
    </router-link>
    <router-link
      v-if="claimableCount"
      class="credits-item"
      :to="creditsTarget"
      :title="claimTitle"
      :aria-label="claimTitle"
      data-test="entry-claim"
    >
      <span class="credits-item-icon"><AppIcon name="gift" :size="20" /></span>
      <span class="credits-item-label">领取奖励</span>
      <span class="credits-item-state badge">{{ claimableCount }}</span>
    </router-link>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import AppIcon from './AppIcon.vue'
import { CREDITS_CHANGED_EVENT, growthApi, type CreditOverview } from '@/api/growth'

const emit = defineEmits<{ overview: [CreditOverview | undefined] }>()
const overview = ref<CreditOverview>()
const creditsTarget = { name: 'Settings', query: { section: 'ai-credits' } }
const claimableCount = computed(() => overview.value?.tasks.filter(task => task.state === 'CLAIMABLE').length ?? 0)
const checkinTitle = computed(() => overview.value?.checkin.done
  ? '今日已签到，查看 AI 额度'
  : `每日签到可得 ${overview.value?.checkin.credit ?? 0} 次 AI 额度`)
const claimTitle = computed(() => `${claimableCount.value} 项奖励待领取`)

let periodTimer: number | undefined
let disposed = false
let loading = false

// 概览同时带回服务端时间与签到周期结束时间，按周期边界自动刷新，
// 用户跨天不刷新页面也能从“今日已签到”回到可签到状态。
async function refresh() {
  if (loading || disposed) return
  loading = true
  try {
    const response = await growthApi.overview()
    if (disposed) return
    const snapshot = response.data
    overview.value = snapshot
    window.clearTimeout(periodTimer)
    const delay = Date.parse(snapshot.checkin.endsAt) - Date.parse(snapshot.serverTime)
    if (delay > 0) periodTimer = window.setTimeout(() => void refresh(), delay + 200)
  } catch {
    // 成长体系关闭或未登录时保持隐藏，不在侧边栏留下空壳
    overview.value = undefined
  } finally {
    loading = false
  }
}

async function bootstrap() {
  try {
    const response = await growthApi.available()
    if (disposed || response.data !== true) return
    await refresh()
  } catch { /* 开关接口失败时按关闭处理 */ }
}

const onFocus = () => { void refresh() }
const onCreditsChanged = () => { void refresh() }

// 侧边栏用户区要显示积分数，概览变化时同步抛给 Layout
watch(overview, snapshot => emit('overview', snapshot), { immediate: true })

onMounted(() => {
  void bootstrap()
  window.addEventListener('focus', onFocus)
  window.addEventListener(CREDITS_CHANGED_EVENT, onCreditsChanged)
})
onUnmounted(() => {
  disposed = true
  window.clearTimeout(periodTimer)
  window.removeEventListener('focus', onFocus)
  window.removeEventListener(CREDITS_CHANGED_EVENT, onCreditsChanged)
})
</script>

<style scoped>
.credits-entry {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin-bottom: 6px;
}

.credits-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 6px;
  border: 1px solid transparent;
  border-radius: 8px;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 500;
  text-decoration: none;
  transition: background 0.15s, color 0.15s;
}
.credits-item:hover {
  background: var(--bg-tertiary);
  color: var(--text-primary);
}
.credits-item:focus-visible {
  outline: 2px solid var(--primary);
  outline-offset: 1px;
}

/* 可签到时按参考图做浅色高亮，突出当天可领的动作 */
.credits-item.cta {
  background: #FFFBEB;
  border-color: #FDE68A;
}
.credits-item.cta:hover {
  background: #FEF3C7;
}
.credits-item.cta .credits-item-label {
  color: #92400E;
}

.credits-item-icon {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  flex-shrink: 0;
}

.credits-item-label {
  min-width: 0;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.credits-item-state {
  margin-left: auto;
  flex-shrink: 0;
  font-size: 11px;
  font-weight: 500;
  color: var(--text-muted);
}
.credits-item-state.pill {
  padding: 0 7px;
  border-radius: 9px;
  border: 1px solid #FBBF24;
  background: #fff;
  color: #B45309;
  font-weight: 600;
  line-height: 17px;
}
.credits-item-state.badge {
  min-width: 18px;
  padding: 0 5px;
  border-radius: 9px;
  background: var(--danger);
  color: #fff;
  line-height: 18px;
  text-align: center;
}

@media (max-width: 850px) {
  .credits-item {
    justify-content: center;
    padding: 8px 6px;
    position: relative;
  }
  .credits-item-label { display: none; }
  .credits-item-state {
    position: absolute;
    top: 11px;
    right: 4px;
    margin-left: 0;
  }
  /* 折叠态宽度不足，状态提示收成圆点：蓝点=可签到，红点=有奖励可领 */
  .credits-item-state.pill,
  .credits-item-state.badge {
    min-width: 0;
    width: 8px;
    height: 8px;
    padding: 0;
    border-radius: 50%;
    border-color: transparent;
    font-size: 0;
    line-height: 8px;
    box-shadow: 0 0 0 2px var(--bg-primary);
  }
  .credits-item-state.pill { background: var(--primary); }
}
</style>

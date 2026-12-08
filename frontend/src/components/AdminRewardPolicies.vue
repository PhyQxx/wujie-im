<template>
  <section class="admin-list" aria-labelledby="rewards-heading">
    <div class="admin-list-toolbar">
      <h3 id="rewards-heading">奖励配置</h3>
      <el-button :loading="loading" @click="refresh">刷新</el-button>
    </div>
    <div v-for="group in groups" :key="group.key" class="policy-card">
      <div class="policy-head">
        <h4>{{ group.label }}</h4>
        <span class="policy-schedule">{{ scheduleText(group.key) }}</span>
      </div>
      <template v-if="versions[group.key]">
        <form class="policy-form" @submit.prevent="save(group.key)">
          <div v-for="field in group.fields" :key="field.key" class="policy-field">
            <span class="policy-label">
              {{ field.label }}
              <em>当前 {{ versions[group.key].current.values[field.key] }}</em>
            </span>
            <el-input-number
              v-model="drafts[group.key][field.key]"
              :min="field.min"
              :max="field.max"
              :precision="0"
              controls-position="right"
            />
          </div>
          <div class="policy-field policy-reason">
            <span class="policy-label">修改原因</span>
            <el-input v-model="reasons[group.key]" maxlength="256" placeholder="填写修改原因" />
          </div>
          <el-button type="primary" native-type="submit" :loading="saving === group.key">保存</el-button>
        </form>
      </template>
    </div>
    <h4 class="policy-history-heading">配置历史</h4>
    <el-table class="admin-list-table" :data="history" empty-text="暂无历史">
      <el-table-column label="配置范围" min-width="110"><template #default="{ row }">{{ groups.find(g => g.key === row.scope)?.label }}</template></el-table-column>
      <el-table-column label="版本" prop="policy.versionId" width="82" />
      <el-table-column label="生效时间" min-width="150"><template #default="{ row }">{{ growthTime(row.policy.effectiveAt) }}</template></el-table-column>
      <el-table-column label="配置值" min-width="240">
        <template #default="{ row }">{{ groups.find(g => g.key === row.scope)?.fields.map(f => f.label + ' ' + row.policy.values[f.key]).join(' · ') }}</template>
      </el-table-column>
      <el-table-column label="操作人" prop="policy.operatorId" min-width="95" />
      <el-table-column label="原因" prop="policy.reason" min-width="130" />
    </el-table>
    <el-button class="growth-more" v-if="cursor" :loading="loading" @click="load(false)">加载更多</el-button>
  </section>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { growthApi, growthTime } from '@/api/growth'
import '@/styles/growth.css'

type Scope = 'REGISTRATION' | 'DAILY' | 'WEEKLY'
interface Policy { versionId: string; values: Record<string, number>; effectiveAt: string; operatorId?: string; reason?: string }
const groups = [
  { key: 'REGISTRATION', label: '新人赠送', schedule: '保存后对新注册生效', fields: [
    { key: 'signupCredit', label: '注册奖励', min: 0, max: 100000 }
  ] },
  { key: 'DAILY', label: '每日奖励', schedule: '次日 00:00 生效', fields: [
    { key: 'checkinCredit', label: '签到奖励', min: 1, max: 100000 },
    { key: 'aiChatTarget', label: 'AI 私聊次数门槛', min: 1, max: 100 },
    { key: 'aiChatCredit', label: 'AI 任务奖励', min: 1, max: 100000 }
  ] },
  { key: 'WEEKLY', label: '每周与邀请奖励', schedule: '下周一 00:00 生效', fields: [
    { key: 'checkinDaysTarget', label: '签到天数门槛', min: 1, max: 7 },
    { key: 'weeklyCredit', label: '每周任务奖励', min: 1, max: 100000 },
    { key: 'inviteCredit', label: '每位好友奖励', min: 1, max: 100000 },
    { key: 'inviteMaxUsers', label: '每周邀请名额', min: 0, max: 1000 }
  ] }
] as const
const versions = reactive<Partial<Record<Scope, { current: Policy; scheduled: Policy }>>>({})
const drafts = reactive<Record<Scope, Record<string, number>>>({ REGISTRATION: {}, DAILY: {}, WEEKLY: {} })
const reasons = reactive({ REGISTRATION: '', DAILY: '', WEEKLY: '' })
const history = ref<{ scope: Scope; policy: Policy }[]>([])
const cursor = ref<string | null>(null)
const loading = ref(false)
const saving = ref<Scope>()

function scheduleText(scope: Scope) {
  const version = versions[scope]
  if (!version) return ''
  if (version.current.versionId !== version.scheduled.versionId) {
    return `下一版本生效 ${growthTime(version.scheduled.effectiveAt)}`
  }
  return groups.find(group => group.key === scope)?.schedule || ''
}

async function load(reset: boolean) {
  if (loading.value) return
  loading.value = true
  try {
    const { data } = await growthApi.policies(reset ? null : cursor.value)
    if (reset) {
      for (const { key } of groups) {
        versions[key] = data[key]
        drafts[key] = { ...data[key].scheduled.values }
      }
    }
    history.value = reset ? data.history : [...history.value, ...data.history]
    cursor.value = data.nextCursor
  } catch { /* 请求层展示反馈 */ }
  finally { loading.value = false }
}
function refresh() { return load(true) }
async function save(scope: Scope) {
  const version = versions[scope]?.scheduled.versionId
  if (!version || saving.value) return
  if (!reasons[scope].trim()) {
    ElMessage.warning('请填写修改原因')
    return
  }
  saving.value = scope
  try {
    await growthApi.savePolicy(scope, version, drafts[scope], reasons[scope])
    reasons[scope] = ''
    ElMessage.success('奖励配置已保存')
    await refresh()
  } catch { /* 请求层展示反馈 */ }
  finally { saving.value = undefined }
}
onMounted(refresh)
</script>

<style scoped>
.policy-card {
  padding: 0 0 18px;
  margin-bottom: 18px;
  border: 0;
  border-bottom: 1px solid var(--border);
  border-radius: 0;
}

.policy-card:last-of-type { padding-bottom: 0; margin-bottom: 0; border-bottom: 0; }

.policy-head {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 8px;
  margin-bottom: 10px;
}

.policy-head h4 { font-size: 14px; font-weight: 600; }
.policy-schedule { color: var(--text-secondary); font-size: 12px; }

.policy-form {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: 12px;
}

.policy-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.policy-label {
  display: flex;
  align-items: baseline;
  gap: 6px;
  color: var(--text-secondary);
  font-size: 12px;
  line-height: 1.4;
}

.policy-label em {
  color: #9CA3AF;
  font-style: normal;
  font-size: 11px;
}

.policy-reason { flex: 1 1 200px; min-width: 170px; }
.policy-form .el-button { flex: 0 0 auto; margin: 0; }
.policy-history-heading { margin: 20px 0 10px; font-size: 14px; font-weight: 600; }
</style>

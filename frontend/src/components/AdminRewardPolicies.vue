<template>
  <section class="admin-list" aria-labelledby="rewards-heading">
    <div class="admin-list-toolbar">
      <h3 id="rewards-heading">奖励配置</h3>
      <el-button :loading="loading" @click="refresh">刷新</el-button>
    </div>
    <div v-for="group in groups" :key="group.key" class="growth-card policy-card">
      <h4>{{ group.label }}</h4>
      <template v-if="versions[group.key]">
        <p>{{ versions[group.key].current.versionId !== versions[group.key].scheduled.versionId
          ? '下一版本生效 ' + growthTime(versions[group.key].scheduled.effectiveAt) : group.schedule }}</p>
        <el-form inline label-position="top" @submit.prevent="save(group.key)">
          <el-form-item v-for="field in group.fields" :key="field.key" :label="field.label">
            <el-input-number v-model="drafts[group.key][field.key]" :min="field.min" :max="field.max" :precision="0" />
            <p>当前 {{ versions[group.key].current.values[field.key] }}</p>
          </el-form-item>
          <el-form-item label="修改原因"><el-input v-model="reasons[group.key]" maxlength="256" /></el-form-item>
          <el-button type="primary" native-type="submit" :loading="saving === group.key" :disabled="!reasons[group.key].trim() || !!saving">保存</el-button>
        </el-form>
      </template>
    </div>
    <h4>配置历史</h4>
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
  if (!version || !reasons[scope].trim()) return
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
.policy-card { margin-bottom: 12px; }
</style>

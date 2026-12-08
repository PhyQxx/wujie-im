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
      <form class="quota-filters" @submit.prevent>
        <el-select-v2
          v-model="userId"
          class="filter-user"
          :options="userOptions"
          :filter-method="(query: string) => userQuery = query"
          :loading="usersLoading"
          :no-data-text="userQuery ? '未找到匹配的用户' : '暂无用户'"
          loading-text="正在加载用户"
          placeholder="搜索用户名、昵称、手机号或 ID"
          filterable
          clearable
          :disabled="saving"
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
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { growthApi } from '@/api/growth'
import { adminApi } from '@/api/admin'
import type { User } from '@/types'
import request from '@/utils/request'
import AdminCredits from './AdminCredits.vue'
import AdminRewardPolicies from './AdminRewardPolicies.vue'
import AdminGrowthRecovery from './AdminGrowthRecovery.vue'

const growth = ref<boolean>()
const users = ref<User[]>([])
const usersLoading = ref(false)
const userQuery = ref('')
const userId = ref<number>()
const limit = ref<number>()
const quotaLoading = ref(false)
const saving = ref(false)

const userOptions = computed(() => {
  const term = userQuery.value.trim().toLowerCase()
  return users.value
    .map(user => {
      const name = user.nickname && user.nickname !== user.username ? `${user.nickname}（${user.username}）` : user.username
      return {
        value: user.id,
        label: `${name} · #${user.id}`,
        keywords: [user.username, user.nickname, user.phone, String(user.id)].map(value => value?.toLowerCase() || '')
      }
    })
    .filter(option => !term || option.keywords.some(value => value.includes(term)))
})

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

async function save() {
  if (saving.value || quotaLoading.value) return
  if (userId.value == null) { ElMessage.warning('请选择用户'); return }
  if (limit.value == null) { ElMessage.warning('请填写每日次数'); return }
  saving.value = true
  try {
    await request.put(`/admin/ai-quota/${userId.value}`, { limit: limit.value })
    ElMessage.success('已保存')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  try { growth.value = (await growthApi.available()).data === true } catch { growth.value = false }
  if (growth.value === false) void loadUsers()
})
</script>

<style scoped>
.quota-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.quota-filters .el-button { margin: 0; }
.filter-user { width: min(100%, 260px); }
.filter-limit { flex: 0 0 auto; width: 150px; }
</style>

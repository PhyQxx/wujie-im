<template>
  <section aria-label="频道处置日志">
    <form class="audit-filters" @submit.prevent="search">
      <el-input v-model="channelId" aria-label="筛选频道 ID" placeholder="频道 ID" inputmode="numeric" clearable />
      <el-select v-model="action" aria-label="处置动作" placeholder="处置动作" clearable>
        <el-option v-for="(label, value) in channelActionLabels" :key="value" :label="label" :value="value" />
      </el-select>
      <el-select v-model="origin" aria-label="处置来源" placeholder="操作来源" clearable>
        <el-option label="平台" value="PLATFORM" /><el-option label="频道主" value="OWNER" />
      </el-select>
      <el-button native-type="submit" type="primary">查询</el-button>
    </form>
    <p v-if="error" role="alert">{{ error }} <el-button link @click="load(page)">重试</el-button></p>
    <el-table v-else v-loading="loading" :data="rows" stripe row-key="actionId" empty-text="暂无频道处置记录">
      <el-table-column label="时间" min-width="166"><template #default="{ row }">{{ date(row.occurredAt) }}</template></el-table-column>
      <el-table-column label="频道 ID" width="96">
        <template #default="{ row }"><router-link :to="{ name: 'AdminChannels', query: { channelId: row.channelId } }">{{ row.channelId }}</router-link></template>
      </el-table-column>
      <el-table-column prop="actorId" label="操作者 ID" width="105" />
      <el-table-column label="动作" width="135"><template #default="{ row }">{{ actionLabel(row) }}</template></el-table-column>
      <el-table-column label="状态变化" min-width="150">
        <template #default="{ row }">{{ statusLabel(row.fromStatus) }} → {{ statusLabel(row.toStatus) }}</template>
      </el-table-column>
      <el-table-column label="内部原因" prop="internalReason" min-width="147" show-overflow-tooltip />
      <el-table-column label="对外说明" prop="publicExplanation" min-width="147" show-overflow-tooltip />
      <el-table-column label="结果" width="76"><template #default>成功</template></el-table-column>
    </el-table>
    <el-pagination v-if="total > 0 && !error" layout="total, prev, pager, next" :total="total" :page-size="20"
      :current-page="page" aria-label="频道处置日志分页" @current-change="load" />
  </section>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import dayjs from 'dayjs'
import { channelAdminApi, channelActionLabels, channelStatusLabels, type ChannelAction, type ChannelAuditRow,
  type ChannelStatus } from '@/api/channelAdmin'

const channelId = ref(''), action = ref<ChannelAction>(), origin = ref('')
let applied: { channelId?: string; action?: ChannelAction; origin?: string } = {}
const rows = ref<ChannelAuditRow[]>([]), total = ref(0), page = ref(1)
const loading = ref(false), error = ref('')
let sequence = 0
const date = (value: string) => dayjs(value).format('YYYY-MM-DD HH:mm:ss')
const statusLabel = (status: ChannelStatus) => channelStatusLabels[status]
const actionLabel = (row: ChannelAuditRow) => row.origin === 'OWNER' ? '频道主解散' : channelActionLabels[row.action]

function search() {
  applied = { channelId: channelId.value.trim() || undefined, action: action.value || undefined, origin: origin.value || undefined }
  void load(1)
}
async function load(target: number) {
  const requestId = ++sequence
  page.value = target
  loading.value = true
  error.value = ''
  try {
    const result = await channelAdminApi.audit({ ...applied, page: target })
    if (requestId !== sequence) return
    rows.value = result.items
    total.value = result.total
  } catch (failure: any) {
    if (requestId === sequence) error.value = failure?.msg || '频道处置日志加载失败'
  } finally { if (requestId === sequence) loading.value = false }
}
onMounted(() => load(1))
</script>

<style scoped>
.audit-filters { display: grid; grid-template-columns: repeat(3, minmax(110px, 160px)) auto; gap: 8px; justify-content: start; margin-bottom: 12px; }
.el-pagination { justify-content: flex-end; margin-top: 12px; }
@media (max-width: 650px) { .audit-filters { grid-template-columns: repeat(2, minmax(110px, 1fr)); } }
</style>

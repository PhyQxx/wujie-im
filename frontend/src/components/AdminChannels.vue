<template>
  <section class="admin-list" aria-label="频道管理">
    <form class="channel-filters" @submit.prevent="search">
      <el-input v-model="filters.id" aria-label="频道 ID" placeholder="频道 ID" inputmode="numeric" clearable />
      <el-input v-model="filters.keyword" aria-label="频道名称" placeholder="频道名称" maxlength="100" clearable />
      <el-select v-model="filters.type" aria-label="可见性" placeholder="可见性" clearable @change="changeType">
        <el-option label="公开" value="PUBLIC" /><el-option label="私密" value="PRIVATE" />
      </el-select>
      <el-select v-model="filters.status" aria-label="频道状态" placeholder="频道状态" clearable>
        <el-option v-for="(label, value) in channelStatusLabels" :key="value" :label="label" :value="value" />
      </el-select>
      <el-select v-model="filters.needAudit" aria-label="加入审批" placeholder="加入审批" :disabled="filters.type === 'PRIVATE'" clearable>
        <el-option label="需审批" value="1" /><el-option label="直接加入" value="0" />
      </el-select>
      <el-button type="primary" native-type="submit">查询</el-button>
      <el-button native-type="button" @click="reset">重置</el-button>
      <el-button native-type="button" @click="reportsOpen = true">频道举报</el-button>
    </form>
    <ChannelReports v-model="reportsOpen" admin @channel="showDetail" />

    <div v-if="listError" class="channel-error" role="alert">
      {{ listError }} <el-button link type="primary" @click="loadList(page)">重试</el-button>
    </div>
    <el-table v-else v-loading="loading" :data="rows" stripe row-key="id" :empty-text="hasFilters ? '没有匹配的频道' : '暂无频道'">
      <el-table-column prop="id" label="ID" width="92" />
      <el-table-column prop="name" label="频道名称" min-width="155" show-overflow-tooltip />
      <el-table-column label="可见性" width="90"><template #default="{ row }">{{ visibility(row) }}</template></el-table-column>
      <el-table-column prop="ownerId" label="频道主 ID" min-width="115" />
      <el-table-column prop="memberCount" label="成员数" width="90" />
      <el-table-column label="加入审批" width="105"><template #default="{ row }">{{ approval(row) }}</template></el-table-column>
      <el-table-column label="状态" width="105">
        <template #default="{ row }"><el-tag :type="statusTone(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag></template>
      </el-table-column>
      <el-table-column label="创建时间" min-width="166"><template #default="{ row }">{{ date(row.createTime) }}</template></el-table-column>
      <el-table-column label="操作" width="92" align="right">
        <template #default="{ row }"><el-button link type="primary" @click="showDetail(row.id)">查看</el-button></template>
      </el-table-column>
    </el-table>
    <el-pagination v-if="total > 0 && !listError" :current-page="page" :page-size="20" :total="total"
      layout="total, prev, pager, next" aria-label="频道列表分页" @current-change="loadList" />

    <el-drawer :model-value="Boolean(detailId)" title="频道详情" size="min(520px, 100vw)" @update:model-value="closeDetail">
      <div v-if="detailError" role="alert">{{ detailError }} <el-button link @click="loadDetail()">重试</el-button></div>
      <p v-else-if="detailLoading" role="status">正在加载频道…</p>
      <template v-else-if="detail">
        <h3 class="detail-name">{{ detail.name }}</h3>
        <el-descriptions :column="1" border>
          <el-descriptions-item label="频道 ID">{{ detail.id }}</el-descriptions-item>
          <el-descriptions-item label="可见性">{{ visibility(detail) }}</el-descriptions-item>
          <el-descriptions-item label="频道主 ID">{{ detail.ownerId ?? '—' }}</el-descriptions-item>
          <el-descriptions-item label="成员数">{{ detail.memberCount }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ statusLabel(detail.status) }}</el-descriptions-item>
          <template v-if="detail.type === 'PUBLIC'">
            <el-descriptions-item label="加入审批">{{ approval(detail) }}</el-descriptions-item>
            <el-descriptions-item label="创建时间">{{ date(detail.createTime) }}</el-descriptions-item>
            <el-descriptions-item label="频道简介">{{ detail.description || '—' }}</el-descriptions-item>
          </template>
        </el-descriptions>
        <div v-if="detail.status !== 'DISSOLVED'" class="detail-actions">
          <el-button v-if="detail.status === 'ACTIVE'" @click="begin('SUSPEND')">暂停频道</el-button>
          <el-button v-else type="primary" @click="begin('RESTORE')">恢复频道</el-button>
          <el-button type="danger" plain @click="begin('DISSOLVE')">强制解散</el-button>
        </div>
      </template>
    </el-drawer>

    <el-dialog v-model="actionOpen" :title="action ? channelActionLabels[action] : ''" width="min(500px, 94vw)" append-to-body
      :close-on-click-modal="false" :close-on-press-escape="!submitting" :show-close="!submitting">
      <template v-if="detail && action">
        <p>{{ detail.name }}（ID {{ detail.id }}）</p>
        <p v-if="action === 'DISSOLVE'">解散后成员立即失去历史访问权限，邀请链接失效。请核对并输入频道 ID。</p>
        <p v-else-if="action === 'SUSPEND'">暂停期间成员可查看历史，加入和发言将停用。</p>
        <el-form label-position="top" @submit.prevent="submit">
          <el-form-item v-if="action === 'DISSOLVE'" label="确认频道 ID">
            <el-input v-model="form.confirmChannelId" aria-label="确认频道 ID" inputmode="numeric" :disabled="submitting" />
          </el-form-item>
          <el-form-item label="内部处置原因">
            <el-input v-model="form.internalReason" aria-label="内部处置原因" type="textarea" :rows="3" :disabled="submitting" />
          </el-form-item>
          <el-form-item label="对外说明（将发送给全体成员）">
            <el-input v-model="form.publicExplanation" aria-label="对外说明" type="textarea" :rows="3" :disabled="submitting" />
          </el-form-item>
        </el-form>
      </template>
      <p v-if="actionError" role="alert">{{ actionError }}</p>
      <template #footer>
        <el-button :disabled="submitting" @click="actionOpen = false">取消</el-button>
        <el-button :type="action === 'DISSOLVE' ? 'danger' : 'primary'" :disabled="!canSubmit" :loading="submitting" @click="submit">确认处置</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import dayjs from 'dayjs'
import ChannelReports from './ChannelReports.vue'
import { desktopId } from '@/utils/desktop'
import { channelAdminApi, channelActionLabels, channelStatusLabels, type AdminChannelRow,
  type ChannelAction, type ChannelActionInput, type ChannelStatus } from '@/api/channelAdmin'

const route = useRoute(), router = useRouter()
const reportsOpen = ref(false)
const filters = reactive({ id: '', keyword: '', type: '', status: '', needAudit: '' })
const applied = ref({ ...filters })
const rows = ref<AdminChannelRow[]>([]), total = ref(0), page = ref(1)
const loading = ref(false), listError = ref('')
const detailId = computed(() => typeof route.query.channelId === 'string' && /^\d{1,19}$/.test(route.query.channelId) ? route.query.channelId : '')
const detail = ref<AdminChannelRow>(), version = ref(''), detailError = ref(''), detailLoading = ref(false)
const action = ref<ChannelAction>(), actionOpen = ref(false), submitting = ref(false), actionError = ref('')
const form = reactive({ confirmChannelId: '', internalReason: '', publicExplanation: '' })
const hasFilters = computed(() => Object.values(applied.value).some(Boolean))
const validText = (text: string) => text.trim().length > 0 && Array.from(text.trim()).length <= 500
const canSubmit = computed(() => Boolean(detail.value && action.value && version.value && validText(form.internalReason)
  && validText(form.publicExplanation) && (action.value !== 'DISSOLVE' || form.confirmChannelId.trim() === detail.value.id)))
let listRequest = 0, detailRequest = 0
let lastAttempt: { signature: string; key: string } | undefined

const visibility = (row: AdminChannelRow) => row.type === 'PRIVATE' ? '私密' : '公开'
const approval = (row: AdminChannelRow) => row.needAudit === undefined ? '—' : row.needAudit ? '需审批' : '直接加入'
const statusLabel = (status: ChannelStatus) => channelStatusLabels[status]
const statusTone = (status: ChannelStatus) => status === 'ACTIVE' ? 'success' : status === 'SUSPENDED' ? 'warning' : 'info'
const date = (value?: string) => value ? dayjs(value).format('YYYY-MM-DD HH:mm:ss') : '—'

function changeType() { if (filters.type === 'PRIVATE') filters.needAudit = '' }
function search() {
  applied.value = { ...filters, id: filters.id.trim(), keyword: filters.keyword.trim() }
  void loadList(1)
}
function reset() {
  Object.assign(filters, { id: '', keyword: '', type: '', status: '', needAudit: '' })
  search()
}
async function loadList(target: number) {
  const id = ++listRequest
  page.value = target
  loading.value = true
  listError.value = ''
  try {
    const params = Object.fromEntries(Object.entries(applied.value).filter(([, value]) => value))
    const result = await channelAdminApi.list({ ...params, page: target })
    if (id !== listRequest) return
    rows.value = result.items
    total.value = result.total
  } catch (error: any) {
    if (id === listRequest) listError.value = error?.msg || '频道列表加载失败'
  } finally { if (id === listRequest) loading.value = false }
}

function showDetail(id: string) { void router.push({ query: { ...route.query, channelId: id } }) }
function closeDetail(open: boolean) {
  if (!open) void router.replace({ query: { ...route.query, channelId: undefined } })
}
async function loadDetail() {
  const id = ++detailRequest
  const channelId = detailId.value
  detail.value = undefined
  version.value = ''
  detailError.value = ''
  detailLoading.value = Boolean(channelId)
  if (!channelId) return
  try {
    const result = await channelAdminApi.detail(channelId)
    if (id !== detailRequest) return
    detail.value = result.item
    version.value = result.version
  } catch (error: any) {
    if (id === detailRequest) detailError.value = error?.msg || '频道详情加载失败'
  } finally { if (id === detailRequest) detailLoading.value = false }
}

function begin(next: ChannelAction) {
  action.value = next
  actionError.value = ''
  lastAttempt = undefined
  Object.assign(form, { confirmChannelId: '', internalReason: '', publicExplanation: '' })
  actionOpen.value = true
}
async function submit() {
  if (!canSubmit.value || !detail.value || !action.value || submitting.value) return
  const channelId = detail.value.id
  const input: ChannelActionInput = { action: action.value, expectedVersion: version.value,
    internalReason: form.internalReason.trim(), publicExplanation: form.publicExplanation.trim(),
    ...(action.value === 'DISSOLVE' ? { confirmChannelId: form.confirmChannelId.trim() } : {}) }
  const signature = JSON.stringify([channelId, input])
  if (lastAttempt?.signature !== signature) lastAttempt = { signature, key: desktopId() }
  submitting.value = true
  actionError.value = ''
  try {
    await channelAdminApi.apply(channelId, input, lastAttempt.key)
    actionOpen.value = false
    ElMessage.success('频道处置已生效')
    if (channelId === detailId.value) void loadDetail()
    void loadList(page.value)
  } catch (error: any) {
    if (error?.data?.reason === 'CHANNEL_STATE_CONFLICT') {
      actionOpen.value = false
      ElMessage.warning(error.msg)
      if (channelId === detailId.value) void loadDetail()
      void loadList(page.value)
    } else {
      if (error?.data?.reason === 'CHANNEL_IDEMPOTENCY_CONFLICT') lastAttempt = undefined
      actionError.value = error?.msg || '处置结果尚未确认，请重试'
    }
  } finally { submitting.value = false }
}

watch(detailId, () => { actionOpen.value = false; void loadDetail() }, { immediate: true })
onMounted(() => loadList(1))
</script>

<style scoped>
.channel-filters { display: grid; grid-template-columns: minmax(90px, 1fr) minmax(120px, 1.5fr) repeat(3, minmax(98px, 1fr)) auto auto; gap: 8px; margin-bottom: 12px; }
.channel-filters .el-button { margin: 0; }
.channel-error { padding: 12px 0; }
.detail-name { margin-top: 0; overflow-wrap: anywhere; }
.detail-actions { display: flex; gap: 8px; justify-content: flex-end; margin-top: 16px; }
.detail-actions .el-button { margin: 0; }
.el-pagination { justify-content: flex-end; margin-top: 12px; }
@media (max-width: 1000px) { .channel-filters { grid-template-columns: repeat(auto-fit, minmax(105px, 1fr)); } }
</style>

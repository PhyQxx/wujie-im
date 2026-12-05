<template>
  <div>
    <el-button size="small" type="primary" :disabled="paused" @click="createOpen = true">新建邀请链接</el-button>
    <el-button size="small" link :loading="loading" @click="load">刷新</el-button>
    <p v-if="paused" class="invite-status">频道暂停期间，所有链接暂不可用。</p>
    <p v-if="failed" role="status">链接加载失败 <el-button link @click="load">重试</el-button></p>
    <ul v-loading="loading" class="invite-list">
      <li v-for="link in invitations" :key="link.id">
        <strong>{{ link.note || '邀请链接' }}</strong>
        <div class="invite-status">
          {{ labels[link.status] }} · {{ link.usedCount }} 次使用{{ link.maxUses ? ` / ${link.maxUses}` : '' }}
          · {{ link.expiresAt ? formatExpiry(link.expiresAt) : '无到期时间' }}
        </div>
        <div v-if="link.createdBy" class="invite-status">创建人 {{ memberName(link.createdBy) }}</div>
        <div v-if="['ACTIVE', 'SUSPENDED'].includes(link.status)" class="invite-address">
          <input :value="address(link.code)" aria-label="邀请链接地址" readonly @focus="selectText" />
          <el-button size="small" @click="copy(link.code)">复制</el-button>
          <el-button size="small" :loading="revoking === link.id" @click="revoke(link)">撤销</el-button>
        </div>
      </li>
    </ul>
    <el-dialog v-model="createOpen" title="新建邀请链接" width="min(440px, 92vw)" append-to-body>
      <el-form label-position="top" @submit.prevent="create">
        <el-form-item label="内部备注">
          <el-input v-model="note" aria-label="内部备注" maxlength="100" />
        </el-form-item>
        <el-form-item label="有效期">
          <el-select v-model="validDays" aria-label="有效期">
            <el-option label="1 天" :value="1" /><el-option label="7 天" :value="7" />
            <el-option label="30 天" :value="30" /><el-option label="无到期时间" :value="0" />
          </el-select>
        </el-form-item>
        <el-form-item label="成功入频次数上限（可选）">
          <el-input-number v-model="maxUses" aria-label="成功入频次数上限" :min="1" :precision="0" />
        </el-form-item>
        <p v-if="!validDays && !maxUses" role="status">无到期时间的链接需要填写次数上限。</p>
        <el-button type="primary" native-type="submit" :loading="saving" :disabled="paused || (!validDays && !maxUses)">创建链接</el-button>
      </el-form>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/utils/request'
import { useChannelStore } from '@/stores/channel'

type Invite = {
  id: number
  code: string
  note?: string
  createdBy?: number
  expiresAt?: string
  maxUses?: number
  usedCount: number
  status: 'ACTIVE' | 'SUSPENDED' | 'EXPIRED' | 'EXHAUSTED' | 'REVOKED'
}

const props = defineProps<{ channelId: number; open: boolean; memberCount: number; paused: boolean }>()
const channelStore = useChannelStore()
const invitations = ref<Invite[]>([])
const labels = { ACTIVE: '可用', SUSPENDED: '暂停', EXPIRED: '已过期', EXHAUSTED: '次数已用尽', REVOKED: '已撤销' }
const loading = ref(false)
const failed = ref(false)
const createOpen = ref(false)
const note = ref('')
const validDays = ref(7)
const maxUses = ref<number>()
const saving = ref(false)
const revoking = ref<number>()
let sequence = 0

watch([() => props.open, () => props.paused, () => props.memberCount], ([open]) => {
  if (open) void load()
}, { immediate: true })

async function load() {
  const current = ++sequence
  loading.value = true
  failed.value = false
  try {
    const { data } = await request.get(`/channel/${props.channelId}/invites`, { silent: true })
    if (current === sequence) invitations.value = data
  } catch {
    if (current === sequence) failed.value = true
  } finally {
    if (current === sequence) loading.value = false
  }
}

function memberName(id: number) {
  const member = channelStore.members.find(row => row.userId === id)
  return member?.nickname || member?.username || String(id)
}

function formatExpiry(value: string) {
  return new Date(value).toLocaleString() + ' 到期'
}

function address(code: string) {
  return `${location.origin}/channel/join/${encodeURIComponent(code)}`
}

function selectText(event: FocusEvent) {
  if (event.target instanceof HTMLInputElement) event.target.select()
}

async function copy(code: string) {
  try {
    await navigator.clipboard.writeText(address(code))
    ElMessage.success('邀请链接已复制')
  } catch { ElMessage.warning('请选中网址手动复制') }
}

async function create() {
  if (saving.value || props.paused || (!validDays.value && !maxUses.value)) return
  saving.value = true
  try {
    await request.post(`/channel/${props.channelId}/invites`, {
      note: note.value.trim(), validDays: validDays.value, maxUses: maxUses.value
    })
    createOpen.value = false
    note.value = ''
    validDays.value = 7
    maxUses.value = undefined
    await load()
  } catch { /* 请求层提示。 */ }
  finally { saving.value = false }
}

async function revoke(link: Invite) {
  if (revoking.value) return
  try {
    await ElMessageBox.confirm('撤销后此链接将无法用于加入频道。', '撤销邀请链接', {
      type: 'warning', confirmButtonText: '撤销', cancelButtonText: '取消'
    })
  } catch { return }
  revoking.value = link.id
  try {
    await request.delete(`/channel/${props.channelId}/invites/${link.id}`)
    await load()
  } catch { /* 请求层提示。 */ }
  finally { revoking.value = undefined }
}
</script>

<style scoped>
.invite-list { list-style: none; padding: 0; max-height: 250px; overflow: auto; }
.invite-list li { padding: 8px 0; border-bottom: 1px solid var(--el-border-color-lighter); }
.invite-status { font-size: 12px; color: var(--el-text-color-secondary); margin: 4px 0; }
.invite-address { display: flex; gap: 6px; align-items: center; }
.invite-address input { min-width: 0; flex: 1; height: 26px; color: inherit; background: var(--el-fill-color-light); border: 1px solid var(--el-border-color); border-radius: 4px; }
</style>

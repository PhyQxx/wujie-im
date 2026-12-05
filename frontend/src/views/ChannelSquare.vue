<template>
  <div class="square-page">
    <div class="square-header">
      <button type="button" class="back-btn" @click="$router.push('/channels')">
        <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke="currentColor">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="1.5" d="M15 19l-7-7 7-7"></path>
        </svg>
        返回频道
      </button>
      <h2>频道广场</h2>
      <el-button class="application-link" @click="applicationsOpen = true">我的频道申请</el-button>
    </div>
    <div class="square-search">
      <form class="square-filters" @submit.prevent="doSearch()">
        <el-input v-model="keyword" placeholder="搜索频道名称或简介" aria-label="搜索公开频道" maxlength="160" clearable
          :prefix-icon="Search" @clear="doSearch()" />
        <el-select v-model="category" aria-label="频道分类" placeholder="全部分类" clearable @change="doSearch()">
          <el-option v-for="item in channelCategories" :key="item.value" v-bind="item" />
        </el-select>
        <el-button native-type="submit">搜索</el-button>
      </form>
    </div>
    <div v-if="loading && !results.length" class="square-loading" role="status" aria-label="正在加载"><span class="loading-spinner"></span></div>
    <div class="square-list">
      <div v-for="ch in results" :key="ch.id" class="square-card">
        <div class="square-avatar"><AvatarImage :src="ch.avatar">{{ (ch.name || '频')[0] }}</AvatarImage></div>
        <div class="square-info">
          <div class="square-name">
            {{ ch.name }}
            <el-tag v-if="ch.needAudit === 1" size="small" type="warning">需审批</el-tag>
          </div>
          <div class="square-desc">{{ ch.description || '暂无简介' }}</div>
          <div class="square-meta">{{ ch.memberCount }} 名成员 · {{ categoryLabel(ch.category) }}</div>
        </div>
        <div class="square-action">
          <el-button v-if="ch.joined" type="primary" size="small" plain @click="openChannel(ch)">打开频道</el-button>
          <el-tag v-else-if="ch.pending" type="info">待审批</el-tag>
          <el-button v-else type="primary" size="small" :loading="joiningId === ch.id" @click="beginJoin(ch)">
            {{ ch.needAudit === 1 ? '申请加入' : '加入' }}
          </el-button>
        </div>
      </div>
      <div v-if="error" class="square-empty" role="status">频道加载失败 <el-button link @click="doSearch(cursor)">重试</el-button></div>
      <div v-else-if="!results.length && !loading" class="square-empty">没有找到匹配的公开频道</div>
      <el-button v-if="cursor && !error" :loading="loading" @click="doSearch(cursor)">加载更多</el-button>
    </div>
    <el-dialog v-model="applicationFormOpen" title="申请加入频道" width="min(460px, 92vw)">
      <label for="channel-application-reason">申请理由（选填）</label>
      <el-input id="channel-application-reason" v-model="applicationReason" type="textarea" :rows="4" maxlength="500" show-word-limit />
      <template #footer>
        <el-button @click="applicationFormOpen = false">取消</el-button>
        <el-button type="primary" :loading="joiningId != null" @click="submitApplication">提交申请</el-button>
      </template>
    </el-dialog>
    <ChannelApplications v-model="applicationsOpen" @changed="doSearch()" />
  </div>
</template>

<script setup lang="ts">
import AvatarImage from '@/components/AvatarImage.vue'
import ChannelApplications from '@/components/ChannelApplications.vue'
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Search } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { useChannelStore } from '@/stores/channel'
import { channelCategories } from '@/utils/channelCategories'

interface SquareChannel {
  id: number
  name: string
  description?: string
  avatar?: string
  category: string
  needAudit?: number
  memberCount: number
  joined: boolean
  pending?: boolean
}

const channelStore = useChannelStore()
const router = useRouter()
const keyword = ref('')
const category = ref<string>()
const searchKeyword = ref('')
const cursor = ref<string>()
const error = ref(false)
const results = ref<SquareChannel[]>([])
const loading = ref(false)
const joiningId = ref<number>()
const applicationsOpen = ref(false)
const applicationFormOpen = ref(false)
const applicationChannel = ref<SquareChannel>()
const applicationReason = ref('')
let sequence = 0

onMounted(() => void doSearch())

function categoryLabel(value: string) {
  return channelCategories.find(item => item.value === value)?.label
}

async function doSearch(nextCursor?: string) {
  const current = ++sequence
  loading.value = true
  error.value = false
  if (!nextCursor) {
    results.value = []
    cursor.value = undefined
    searchKeyword.value = keyword.value.trim()
  }
  try {
    const page = await channelStore.searchSquare(searchKeyword.value || undefined, category.value || undefined, nextCursor)
    if (current !== sequence) return
    const known = new Set(results.value.map(row => row.id))
    results.value = nextCursor ? results.value.concat(page.items.filter((row: SquareChannel) => !known.has(row.id))) : page.items
    cursor.value = page.nextCursor || undefined
  } catch {
    if (current === sequence) error.value = true
  } finally {
    if (current === sequence) loading.value = false
  }
}

function openChannel(channel: SquareChannel) {
  return router.push({ name: 'Channels', query: { channel: String(channel.id) } })
}

function beginJoin(channel: SquareChannel) {
  if (channel.needAudit !== 1) {
    void join(channel)
    return
  }
  applicationChannel.value = channel
  applicationReason.value = ''
  applicationFormOpen.value = true
}

async function submitApplication() {
  const channel = applicationChannel.value
  if (channel && await join(channel, applicationReason.value.trim())) applicationFormOpen.value = false
}

async function join(ch: SquareChannel, reason?: string) {
  if (joiningId.value) return
  joiningId.value = ch.id
  try {
    const outcome = await channelStore.joinChannel(ch.id, reason)
    if (outcome === 'JOINED') {
      ch.joined = true
      ElMessage.success(`已加入「${ch.name}」`)
      await openChannel(ch)
    } else if (outcome === 'REQUESTED' || outcome === 'PENDING') {
      ch.pending = true
      ElMessage.success('申请已提交，等待频道管理员审批')
    } else if (outcome === 'ALREADY') {
      ch.joined = true
      await openChannel(ch)
    } else {
      ElMessage.warning('该频道为私密频道，需通过邀请链接加入')
      return false
    }
    return true
  } catch (error: any) {
    if (error?.data?.reason === 'CHANNEL_SUSPENDED' || error?.data?.reason === 'CHANNEL_UNAVAILABLE') void doSearch()
  } finally {
    joiningId.value = undefined
  }
}
</script>

<style scoped>
.square-page { flex: 1; overflow-y: auto; background: var(--surface-2, #F9FAFB); }
.square-header {
  display: flex; align-items: center; gap: 12px; padding: 16px 24px;
  background: var(--surface-1, #fff); border-bottom: 1px solid var(--border, #E5E7EB);
  position: sticky; top: 0; z-index: 2;
}
.square-header h2 { font-size: 16px; font-weight: 600; margin: 0; }
.application-link { margin-left: auto; }
.back-btn {
  display: flex; align-items: center; gap: 4px; border: none; background: transparent;
  cursor: pointer; font-size: 13px; font-family: inherit; color: var(--text-secondary, #6B7280);
  padding: 6px 10px; border-radius: 8px;
}
.back-btn:hover { background: var(--surface-3, #F3F4F6); color: var(--text-primary, #111827); }
.back-btn svg { width: 16px; height: 16px; }
.square-search { max-width: 560px; margin: 20px auto 4px; padding: 0 24px; }
.square-filters { display: flex; flex-wrap: wrap; gap: 8px; }
.square-filters .el-input { flex: 1 1 180px; }
.square-filters .el-select { width: 126px; }
.square-list { max-width: 560px; margin: 12px auto 32px; padding: 0 24px; display: flex; flex-direction: column; gap: 12px; }
.square-card {
  display: flex; align-items: center; gap: 14px; padding: 16px;
  background: var(--surface-1, #fff); border: 1px solid var(--border, #E5E7EB); border-radius: 14px;
}
.square-avatar {
  width: 48px; height: 48px; border-radius: 14px; flex-shrink: 0;
  background: linear-gradient(135deg, #4F46E5, #7C3AED);
  display: flex; align-items: center; justify-content: center;
  color: white; font-size: 18px; font-weight: 600;
}
.square-info { flex: 1; min-width: 0; }
.square-name { font-size: 14px; font-weight: 600; color: var(--text-primary, #111827); display: flex; align-items: center; gap: 6px; }
.square-desc {
  font-size: 12px; color: var(--text-secondary, #6B7280); margin-top: 3px;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.square-meta { font-size: 11px; color: var(--text-muted, #9CA3AF); margin-top: 3px; }
.square-loading { display: flex; justify-content: center; padding: 60px; }
.square-empty { text-align: center; color: var(--text-secondary, #6B7280); padding: 48px 0; font-size: 13px; }
.loading-spinner {
  display: inline-block; width: 20px; height: 20px;
  border: 3px solid var(--border, #E5E7EB); border-top-color: var(--primary, #4F46E5);
  border-radius: 50%; animation: spin 0.8s linear infinite;
}
@keyframes spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }
</style>

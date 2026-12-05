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
    </div>
    <div class="square-search">
      <el-input v-model="keyword" placeholder="搜索公开频道…" clearable :prefix-icon="Search"
        @keyup.enter="doSearch" @clear="doSearch" />
    </div>
    <div v-if="loading" class="square-loading"><span class="loading-spinner"></span></div>
    <div v-else class="square-list">
      <div v-for="ch in results" :key="ch.id" class="square-card">
        <div class="square-avatar"><AvatarImage :src="ch.avatar">{{ (ch.name || '频')[0] }}</AvatarImage></div>
        <div class="square-info">
          <div class="square-name">
            {{ ch.name }}
            <el-tag v-if="ch.needAudit === 1" size="small" type="warning">需审批</el-tag>
          </div>
          <div class="square-desc">{{ ch.description || '暂无简介' }}</div>
          <div class="square-meta">{{ ch.memberCount }} 名成员</div>
        </div>
        <div class="square-action">
          <el-tag v-if="ch.joined" type="success">已加入</el-tag>
          <el-button v-else type="primary" size="small" :loading="joiningId === ch.id" @click="join(ch)">加入</el-button>
        </div>
      </div>
      <div v-if="!results.length" class="square-empty">没有找到匹配的公开频道</div>
    </div>
  </div>
</template>

<script setup lang="ts">
import AvatarImage from '@/components/AvatarImage.vue'
import { onMounted, ref } from 'vue'
import { Search } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { useChannelStore } from '@/stores/channel'

interface SquareChannel {
  id: number
  name: string
  description?: string
  avatar?: string
  needAudit?: number
  memberCount: number
  joined: boolean
}

const channelStore = useChannelStore()
const keyword = ref('')
const results = ref<SquareChannel[]>([])
const loading = ref(false)
const joiningId = ref<number>()

onMounted(doSearch)

async function doSearch() {
  loading.value = true
  try {
    results.value = await channelStore.searchSquare(keyword.value.trim() || undefined)
  } catch { /* 请求层提示 */ } finally {
    loading.value = false
  }
}

async function join(ch: SquareChannel) {
  if (joiningId.value) return
  joiningId.value = ch.id
  try {
    const outcome = await channelStore.joinChannel(ch.id)
    if (outcome === 'JOINED') {
      ch.joined = true
      ElMessage.success(`已加入「${ch.name}」`)
    } else if (outcome === 'REQUESTED' || outcome === 'PENDING') {
      ElMessage.success('申请已提交，等待频道管理员审批')
    } else if (outcome === 'ALREADY') {
      ch.joined = true
      ElMessage.info('你已是该频道成员')
    } else {
      ElMessage.warning('该频道为私密频道，需通过邀请链接加入')
    }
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
.back-btn {
  display: flex; align-items: center; gap: 4px; border: none; background: transparent;
  cursor: pointer; font-size: 13px; font-family: inherit; color: var(--text-secondary, #6B7280);
  padding: 6px 10px; border-radius: 8px;
}
.back-btn:hover { background: var(--surface-3, #F3F4F6); color: var(--text-primary, #111827); }
.back-btn svg { width: 16px; height: 16px; }
.square-search { max-width: 560px; margin: 20px auto 4px; padding: 0 24px; }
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

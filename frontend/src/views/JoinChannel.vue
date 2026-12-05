<template>
  <div class="join-page">
    <div class="join-card">
      <div v-if="loading" class="join-loading"><span class="loading-spinner"></span></div>
      <template v-else-if="channel">
        <div class="join-avatar"><AvatarImage :src="channel.avatar">{{ (channel.name || '频')[0] }}</AvatarImage></div>
        <h2>{{ channel.name }}</h2>
        <p class="join-desc">{{ channel.description || '暂无简介' }}</p>
        <p class="join-meta">{{ channel.memberCount }} 名成员 · {{ channel.type === 'PRIVATE' ? '私密频道' : '公开频道' }}</p>
        <el-button type="primary" size="large" :loading="joining" @click="join">加入频道</el-button>
      </template>
      <template v-else>
        <div class="join-error-icon">🔗</div>
        <h2>{{ paused ? '频道已暂停' : '邀请链接无效' }}</h2>
        <p class="join-desc">{{ paused ? '频道恢复后可使用有效链接加入。' : '链接可能已失效或被重置，请联系频道主获取新链接。' }}</p>
        <el-button @click="$router.push('/channels')">返回频道</el-button>
      </template>
    </div>
  </div>
</template>

<script setup lang="ts">
import AvatarImage from '@/components/AvatarImage.vue'
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useChannelStore } from '@/stores/channel'

interface InvitePreview {
  id: number
  name: string
  description?: string
  avatar?: string
  type: 'PUBLIC' | 'PRIVATE'
  memberCount: number
}

const route = useRoute()
const router = useRouter()
const channelStore = useChannelStore()
const channel = ref<InvitePreview>()
const loading = ref(true)
const joining = ref(false)
const paused = ref(false)

onMounted(async () => {
  const code = String(route.params.code || '')
  if (!code) {
    loading.value = false
    return
  }
  try {
    channel.value = await channelStore.fetchInviteInfo(code)
  } catch (error: any) {
    paused.value = error?.data?.reason === 'CHANNEL_SUSPENDED'
    channel.value = undefined
  } finally {
    loading.value = false
  }
})

async function join() {
  const code = String(route.params.code || '')
  if (!code) return
  joining.value = true
  try {
    await channelStore.joinByInviteCode(code)
    ElMessage.success(`已加入「${channel.value?.name || '频道'}」`)
    void router.push('/channels')
  } catch (error: any) {
    if (['CHANNEL_SUSPENDED', 'CHANNEL_UNAVAILABLE', 'CHANNEL_INVITE_UNAVAILABLE'].includes(error?.data?.reason)) {
      paused.value = error.data.reason === 'CHANNEL_SUSPENDED'
      channel.value = undefined
    }
  } finally {
    joining.value = false
  }
}
</script>

<style scoped>
.join-page {
  flex: 1; display: flex; align-items: center; justify-content: center;
  background: var(--surface-2, #F9FAFB); overflow-y: auto;
}
.join-card {
  width: min(420px, 92vw); background: var(--surface-1, #fff);
  border: 1px solid var(--border, #E5E7EB); border-radius: 18px;
  padding: 40px 32px; text-align: center;
  display: flex; flex-direction: column; align-items: center; gap: 10px;
  box-shadow: 0 10px 30px rgba(15, 23, 42, 0.06);
}
.join-avatar {
  width: 64px; height: 64px; border-radius: 18px;
  background: linear-gradient(135deg, #4F46E5, #7C3AED);
  display: flex; align-items: center; justify-content: center;
  color: white; font-size: 26px; font-weight: 600; margin-bottom: 6px;
}
.join-card h2 { margin: 0; font-size: 18px; }
.join-desc { margin: 0; font-size: 13px; color: var(--text-secondary, #6B7280); line-height: 1.6; }
.join-meta { margin: 0; font-size: 12px; color: var(--text-muted, #9CA3AF); }
.join-card .el-button { margin-top: 12px; }
.join-error-icon { font-size: 44px; }
.join-loading { padding: 30px; }
.loading-spinner {
  display: inline-block; width: 24px; height: 24px;
  border: 3px solid var(--border, #E5E7EB); border-top-color: var(--primary, #4F46E5);
  border-radius: 50%; animation: spin 0.8s linear infinite;
}
@keyframes spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }
</style>

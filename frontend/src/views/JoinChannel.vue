<template>
  <div class="join-page">
    <div class="join-card">
      <div v-if="loading" class="join-loading" role="status">
        <span class="loading-spinner" aria-hidden="true"></span>
        <p class="join-desc">正在打开频道…</p>
      </div>
      <template v-else-if="channel">
        <div class="join-avatar"><AvatarImage :src="channel.avatar">{{ (channel.name || '频')[0] }}</AvatarImage></div>
        <h2>{{ channel.name }}</h2>
        <p class="join-desc">{{ channel.description || '暂无简介' }}</p>
        <p class="join-meta">{{ channel.memberCount }} 名成员 · {{ channel.type === 'PRIVATE' ? '私密频道' : '公开频道' }}</p>
        <el-button type="primary" size="large" :loading="joining" @click="join">
          {{ signedIn ? '加入频道' : '以访客身份加入' }}
        </el-button>
        <el-button v-if="!signedIn" :disabled="joining" @click="login">登录已有账号</el-button>
        <p v-if="errorMessage" class="join-desc" role="alert">{{ errorMessage }}</p>
        <el-button v-if="retryable && !signedIn" link @click="join">重试</el-button>
      </template>
      <template v-else>
        <h2>{{ errorTitle }}</h2>
        <p class="join-desc" role="alert">{{ errorMessage }}</p>
        <el-button v-if="retryable" type="primary" @click="loadInvite">重试</el-button>
        <el-button v-if="retrySignup" :loading="joining" @click="join">继续上次加入</el-button>
        <el-button v-if="signedIn" @click="$router.push('/channels')">返回频道</el-button>
        <el-button v-else @click="$router.push('/login')">前往登录</el-button>
      </template>
    </div>
  </div>
</template>

<script setup lang="ts">
import AvatarImage from '@/components/AvatarImage.vue'
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useChannelStore } from '@/stores/channel'
import { useUserStore } from '@/stores/user'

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
const userStore = useUserStore()
const channel = ref<InvitePreview>()
const loading = ref(true)
const joining = ref(false)
const signedIn = ref(false)
const retryable = ref(false)
const retrySignup = ref(false)
const errorTitle = ref('')
const errorMessage = ref('')

watch(() => route.params.code, loadInvite, { immediate: true })

async function loadInvite() {
  if (route.name !== 'JoinChannel') return
  const code = String(route.params.code)
  signedIn.value = Boolean(localStorage.getItem('accessToken'))
  loading.value = true
  channel.value = undefined
  errorMessage.value = ''
  retryable.value = false
  retrySignup.value = false
  try {
    const preview = await channelStore.fetchInviteInfo(code)
    if (route.params.code === code) channel.value = preview
  } catch (error) {
    if (route.params.code === code) {
      showError(error)
      retrySignup.value = !signedIn.value && userStore.hasPendingChannelSignup(code)
    }
  } finally {
    if (route.params.code === code) loading.value = false
  }
}

async function join() {
  if (joining.value) return
  const code = String(route.params.code)
  joining.value = true
  errorMessage.value = ''
  retryable.value = false
  try {
    const channelId = localStorage.getItem('accessToken')
      ? await channelStore.joinByInviteCode(code)
      : await userStore.registerForChannel(code)
    await openChannel(code, channelId)
  } catch (error) {
    if (route.params.code === code) showError(error)
  } finally {
    joining.value = false
  }
}

function login() {
  void router.push({ path: '/login', query: { channelInvite: String(route.params.code) } })
}

async function openChannel(code: string, channelId: string) {
  if (route.params.code === code) await router.replace({ name: 'Channels', query: { channel: channelId } })
}

function showError(error: unknown) {
  const failure = error as { data?: { reason?: string }; msg?: string }
  const reason = failure?.data?.reason
  if (reason === 'CHANNEL_SUSPENDED') {
    channel.value = undefined
    retryable.value = false
    errorTitle.value = '频道已暂停'
    errorMessage.value = '频道恢复后可使用有效链接加入。'
  } else if (reason === 'CHANNEL_INVITE_UNAVAILABLE' || reason === 'CHANNEL_UNAVAILABLE') {
    channel.value = undefined
    retryable.value = false
    errorTitle.value = '邀请链接无效'
    errorMessage.value = '链接可能已失效或被重置，请联系频道主获取新链接。'
  } else {
    retryable.value = true
    errorTitle.value = '暂时无法打开频道'
    errorMessage.value = failure?.msg || '请稍后重试。'
  }
}
</script>

<style scoped>
.join-page {
  min-height: 100dvh; display: flex; align-items: center; justify-content: center;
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
.join-loading { padding: 30px; }
.loading-spinner {
  display: inline-block; width: 24px; height: 24px;
  border: 3px solid var(--border, #E5E7EB); border-top-color: var(--primary, #4F46E5);
  border-radius: 50%; animation: spin 0.8s linear infinite;
}
@keyframes spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }
</style>

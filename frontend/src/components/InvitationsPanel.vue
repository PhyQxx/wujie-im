<template>
  <div class="growth-panel" :aria-busy="loading">
    <header class="growth-header"><h3>邀请好友</h3><el-button :loading="loading" @click="refresh">刷新</el-button></header>
    <el-alert v-if="failed" title="邀请信息加载失败，请刷新重试" type="error" :closable="false" show-icon />
    <template v-if="overview">
      <section class="growth-card">
        <h4>我的邀请链接</h4>
        <div v-if="overview.shareUrl" class="growth-actions">
          <el-input ref="urlField" :model-value="overview.shareUrl" readonly aria-label="我的邀请链接" />
          <el-button type="primary" @click="copy">复制链接</el-button>
          <el-button :loading="rotating" @click="rotate">重置链接</el-button>
        </div>
        <el-button v-else type="primary" :loading="rotating" @click="rotate">生成链接</el-button>
      </section>
      <section class="growth-card" aria-label="邀请统计">
        <dl class="growth-stats">
          <div><dt>成功注册</dt><dd>{{ overview.registeredCount }}</dd></div>
          <div><dt>待激活</dt><dd>{{ overview.pendingCount }}</dd></div>
          <div><dt>已获奖励</dt><dd>{{ overview.totalInviteCredit }} 次</dd></div>
          <div><dt>本周剩余名额</dt><dd>{{ Math.max(0, overview.weekRewardLimit - overview.weekRewardedCount) }}</dd></div>
        </dl>
      </section>
      <section v-if="overview.activation" class="growth-card">
        <h4>我的邀请激活</h4>
        <p role="status">{{ rewardStates[overview.activation.status] || overview.activation.status }}</p>
        <p>首次有效 AI 私聊 · {{ overview.activation.firstAiCompleted ? '已完成' : '待完成' }}</p>
        <p>邮箱或手机号验证 · {{ overview.activation.verificationCompleted ? '已完成' : '待完成' }}</p>
        <div v-if="canVerify">
          <el-form label-position="top" @submit.prevent="send">
            <el-form-item label="验证方式">
              <el-select v-model="channel" @change="resetChallenge">
                <el-option v-for="option in overview.activation.availableVerificationChannels" :key="option"
                  :value="option" :label="option === 'EMAIL' ? '邮箱' : '手机号'" />
              </el-select>
            </el-form-item>
            <el-form-item :label="channel === 'EMAIL' ? '邮箱地址' : '带国际区号的手机号'">
              <el-input v-model="target" :type="channel === 'EMAIL' ? 'email' : 'tel'" @input="resetChallenge" />
            </el-form-item>
            <el-button :loading="verifying === 'send'" :disabled="!target.trim() || !!verifying || cooldown > 0" native-type="submit">
              {{ cooldown > 0 ? `${cooldown} 秒后可重发` : '发送验证码' }}
            </el-button>
          </el-form>
          <el-form v-if="challenge" label-position="top" class="growth-verify" @submit.prevent="verify">
            <el-form-item :label="`发送至 ${challenge.maskedTarget} 的验证码`">
              <el-input v-model="code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" />
            </el-form-item>
            <el-button type="primary" :loading="verifying === 'verify'" :disabled="!/^\d{6}$/.test(code) || !!verifying" native-type="submit">
              确认验证
            </el-button>
          </el-form>
        </div>
        <p v-else-if="needsVerification">验证渠道暂未配置，请稍后重试。</p>
      </section>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { actionId, growthApi, rewardStates, type Channel, type Challenge, type InvitationOverview } from '@/api/growth'
import '@/styles/growth.css'

const overview = ref<InvitationOverview>()
const urlField = ref()
const loading = ref(false)
const failed = ref(false)
const rotating = ref(false)
const rotationId = ref<string>()
const verifying = ref('')
const channel = ref<Channel>('EMAIL')
const target = ref('')
const code = ref('')
const challenge = ref<Challenge>()
const resendAt = ref(0)
const now = ref(Date.now())
const cooldown = computed(() => Math.max(0, Math.ceil((resendAt.value - now.value) / 1000)))
const needsVerification = computed(() => {
  const activation = overview.value?.activation
  return !!activation && ((!activation.verificationCompleted && activation.status === 'PENDING') || activation.status === 'IDENTITY_ALREADY_USED')
})
const canVerify = computed(() => needsVerification.value && !!overview.value?.activation?.availableVerificationChannels.length)
let timer = 0

async function refresh() {
  if (loading.value) return
  loading.value = true
  try {
    const response = await growthApi.invitations()
    overview.value = response.data
    const options = overview.value?.activation?.availableVerificationChannels
    if (options?.length && !options.includes(channel.value)) channel.value = options[0]
    failed.value = false
  } catch { failed.value = true }
  finally { loading.value = false }
}

async function rotate() {
  if (rotating.value) return
  if (overview.value?.shareUrl && !rotationId.value) {
    try { await ElMessageBox.confirm('重置后，之前分享的链接将失效。', '重置邀请链接', { type: 'warning' }) }
    catch { return }
  }
  rotating.value = true
  rotationId.value ??= actionId()
  try { await growthApi.rotate(rotationId.value); rotationId.value = undefined; await refresh() }
  catch { /* 请求层展示反馈 */ }
  finally { rotating.value = false }
}

async function copy() {
  if (!overview.value?.shareUrl) return
  try { await navigator.clipboard.writeText(overview.value.shareUrl); ElMessage.success('已复制邀请链接') }
  catch {
    urlField.value?.select()
    if (document.execCommand('copy')) ElMessage.success('已复制邀请链接')
    else ElMessage.info('链接已选中，请按复制快捷键')
  }
}

function resetChallenge() { challenge.value = undefined; code.value = '' }
async function send() {
  verifying.value = 'send'
  try {
    const response = await growthApi.send(channel.value, target.value)
    challenge.value = response.data
    resendAt.value = Date.parse(response.data.resendAt)
    ElMessage.success('验证码已发送')
  } catch { /* 请求层展示反馈 */ }
  finally { verifying.value = '' }
}

async function verify() {
  if (!challenge.value) return
  verifying.value = 'verify'
  try {
    await growthApi.confirm(challenge.value.challengeId, code.value)
    resetChallenge()
    target.value = ''
    ElMessage.success('身份验证成功')
    await refresh()
  } catch { /* 请求层展示反馈 */ }
  finally { verifying.value = '' }
}

onMounted(() => {
  void refresh()
  let ticks = 0
  timer = window.setInterval(() => {
    now.value = Date.now()
    if (++ticks % 5 === 0 && overview.value?.activation?.status === 'PROCESSING') void refresh()
  }, 1000)
  window.addEventListener('focus', refresh)
})
onUnmounted(() => { window.clearInterval(timer); window.removeEventListener('focus', refresh) })
</script>

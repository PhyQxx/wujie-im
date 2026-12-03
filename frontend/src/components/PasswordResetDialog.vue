<template>
  <el-dialog
    v-model="visible"
    title="通过邮箱重置密码"
    width="min(460px, calc(100% - 32px))"
    append-to-body
    :close-on-click-modal="false"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    @open="prepareForm"
    @closed="clearCredentials"
  >
    <el-form label-position="top" @submit.prevent="resetPassword">
      <el-form-item v-if="!account" label="用户名">
        <el-input v-model.trim="form.username" autocomplete="username" :disabled="busy" />
      </el-form-item>
      <el-form-item label="账号邮箱">
        <el-input v-model.trim="form.email" type="email" autocomplete="email" :readonly="!!account" :disabled="busy" />
      </el-form-item>
      <el-form-item label="邮箱验证码">
        <div class="code-field">
          <el-input v-model.trim="form.code" maxlength="6" inputmode="numeric" autocomplete="one-time-code" :disabled="busy" />
          <el-button :loading="sending" :disabled="submitting || resendSeconds > 0" @click="sendCode">
            {{ resendSeconds > 0 ? `${resendSeconds} 秒后重发` : '发送验证码' }}
          </el-button>
        </div>
      </el-form-item>
      <el-form-item label="新密码">
        <el-input v-model="form.password" type="password" autocomplete="new-password" show-password :disabled="busy" />
      </el-form-item>
      <el-form-item label="确认新密码">
        <el-input v-model="form.confirmPassword" type="password" autocomplete="new-password" show-password :disabled="busy" />
      </el-form-item>
      <div class="dialog-actions">
        <el-button :disabled="busy" @click="visible = false">取消</el-button>
        <el-button type="primary" native-type="submit" :loading="submitting" :disabled="sending">重置密码</el-button>
      </div>
    </el-form>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onUnmounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { authApi } from '@/api/auth'

const props = defineProps<{ account?: { username: string; email?: string } }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ reset: [username: string] }>()
const form = reactive({ username: '', email: '', code: '', password: '', confirmPassword: '' })
const sending = ref(false)
const submitting = ref(false)
const busy = computed(() => sending.value || submitting.value)
const now = ref(Date.now())
const cooldowns = reactive(new Map<string, number>())
const emailKey = computed(() => form.email.toLowerCase())
const resendSeconds = computed(() => Math.max(0, Math.ceil(((cooldowns.get(emailKey.value) ?? 0) - now.value) / 1000)))
let timer: number | undefined

function updateCooldowns() {
  now.value = Date.now()
  for (const [email, end] of cooldowns) {
    if (end <= now.value) cooldowns.delete(email)
  }
  if (cooldowns.size === 0) {
    window.clearInterval(timer)
    timer = undefined
  }
}

onUnmounted(() => window.clearInterval(timer))

function prepareForm() {
  form.username = props.account?.username ?? ''
  form.email = props.account?.email?.trim() ?? ''
  clearCredentials()
  updateCooldowns()
}

function clearCredentials() {
  form.code = ''
  form.password = ''
  form.confirmPassword = ''
}

watch(() => [form.username, form.email], () => { form.code = '' })

function validateIdentity() {
  if (!form.username) {
    ElMessage.warning('请输入用户名')
    return false
  }
  if (form.email.length > 254 || !/^[^\s@,;<>]+@[^\s@,;<>]+\.[^\s@,;<>]+$/.test(form.email)) {
    ElMessage.warning('请输入有效邮箱')
    return false
  }
  return true
}

async function sendCode() {
  if (busy.value || resendSeconds.value > 0 || !validateIdentity()) return
  sending.value = true
  try {
    await authApi.sendPasswordResetCode(form.username, form.email)
    now.value = Date.now()
    cooldowns.set(emailKey.value, now.value + 60_000)
    timer ??= window.setInterval(updateCooldowns, 1000)
    ElMessage.success(props.account ? '请查收验证码邮件，验证码 10 分钟内有效' : '如果账号信息匹配，你将收到验证码邮件')
  } catch {
    // The request interceptor displays the service error.
  } finally {
    sending.value = false
  }
}

async function resetPassword() {
  if (busy.value || !validateIdentity()) return
  if (!/^\d{6}$/.test(form.code)) {
    ElMessage.warning('请输入 6 位数字验证码')
    return
  }
  if (form.password.length < 6 || new TextEncoder().encode(form.password).length > 72) {
    ElMessage.warning('新密码至少 6 个字符，最多 72 字节')
    return
  }
  if (form.password !== form.confirmPassword) {
    ElMessage.warning('两次密码不一致')
    return
  }
  submitting.value = true
  try {
    await authApi.resetPassword(form.username, form.email, form.code, form.password)
    ElMessage.success('密码已重置')
    emit('reset', form.username)
    visible.value = false
  } catch {
    // The request interceptor displays the service error.
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.code-field {
  display: flex;
  gap: 8px;
  width: 100%;
}
.dialog-actions {
  display: flex;
  justify-content: flex-end;
  margin-top: 24px;
}
</style>

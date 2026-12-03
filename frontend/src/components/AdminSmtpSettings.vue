<template>
  <section class="admin-list" aria-labelledby="smtp-settings-title" v-loading="action === 'load'">
    <div class="admin-list-toolbar">
      <div>
        <h3 id="smtp-settings-title">SMTP 邮件</h3>
        <p class="admin-list-description">用于发送密码重置验证码。</p>
      </div>
      <el-tag v-if="saved" :type="saved.source === 'UNCONFIGURED' ? 'info' : 'success'" effect="plain">
        {{ sourceLabels[saved.source] }}
      </el-tag>
    </div>

    <el-form v-if="saved" label-position="top" :disabled="Boolean(action)" @submit.prevent="save">
      <div class="smtp-fields">
        <el-form-item label="SMTP 服务器" required>
          <el-input v-model.trim="form.host" placeholder="smtp.example.com" maxlength="253" />
        </el-form-item>
        <el-form-item label="端口" required>
          <el-input-number v-model="form.port" :min="1" :max="65535" :precision="0" :controls="false" />
        </el-form-item>
        <el-form-item label="加密方式" required>
          <el-select v-model="form.security" @change="selectSecurity">
            <el-option label="STARTTLS" value="STARTTLS" />
            <el-option label="SSL/TLS" value="SSL" />
            <el-option label="无加密" value="NONE" />
          </el-select>
        </el-form-item>
        <el-form-item label="发件邮箱" required>
          <el-input v-model.trim="form.from" type="email" maxlength="254" placeholder="noreply@example.com" />
        </el-form-item>
        <el-form-item label="SMTP 认证">
          <el-switch v-model="form.auth" :disabled="form.security === 'NONE'" />
        </el-form-item>
        <template v-if="form.auth">
          <el-form-item label="SMTP 用户名" required>
            <el-input v-model.trim="form.username" maxlength="320" autocomplete="off" />
          </el-form-item>
          <el-form-item label="密码或授权码" :required="!canKeepPassword">
            <el-input v-model="password" type="password" autocomplete="new-password" maxlength="1024"
              :placeholder="canKeepPassword ? '留空保留当前凭据' : '请输入密码或授权码'" />
          </el-form-item>
        </template>
      </div>
      <div class="admin-list-footer">
        <el-button v-if="saved.source === 'ADMIN'" text @click="clearSettings" :loading="action === 'clear'">清除 SMTP 配置</el-button>
        <el-button @click="testConnection" :loading="action === 'test'">测试连接</el-button>
        <el-button type="primary" native-type="submit" :loading="action === 'save'">保存 SMTP 配置</el-button>
      </div>
    </el-form>
    <div v-else-if="!action" class="admin-list-controls">
      <el-button @click="load">重新加载</el-button>
      <el-button v-if="canClear" text @click="clearSettings">清除 SMTP 配置</el-button>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminApi, type SmtpSecurity, type SmtpSettings, type SmtpSettingsView } from '@/api/admin'

const sourceLabels = { ADMIN: '后台配置已启用', UNCONFIGURED: '未配置' }
const defaultPorts: Record<SmtpSecurity, number> = { STARTTLS: 587, SSL: 465, NONE: 25 }
const saved = ref<SmtpSettingsView>()
const form = reactive<SmtpSettings>({ host: '', port: 587, security: 'STARTTLS', auth: true, username: '', from: '' })
const password = ref('')
const action = ref<'load' | 'save' | 'test' | 'clear'>()
const canClear = ref(false)
const canKeepPassword = computed(() => {
  const current = saved.value
  return Boolean(current?.auth && current.passwordConfigured && current.host.toLowerCase() === form.host.toLowerCase()
    && current.port === form.port && current.security === form.security && current.username === form.username)
})

function apply(value: SmtpSettingsView) {
  saved.value = value
  const { host, port, security, auth, username, from } = value
  Object.assign(form, { host, port, security, auth, username, from })
  password.value = ''
  canClear.value = false
}

function selectSecurity(security: SmtpSecurity) {
  form.port = defaultPorts[security]
  if (security === 'NONE') {
    form.auth = false
    password.value = ''
  }
}

function draft() {
  if (!form.host || !form.port || !form.from) {
    ElMessage.warning('请填写 SMTP 服务器、端口和发件邮箱')
    return
  }
  if (form.auth && (!form.username || (!canKeepPassword.value && !password.value))) {
    ElMessage.warning('请填写 SMTP 用户名和密码或授权码')
    return
  }
  return { ...form, password: form.auth ? password.value : undefined }
}

async function load() {
  action.value = 'load'
  try {
    apply((await adminApi.smtpSettings()).data)
  } catch (error) {
    canClear.value = (error as { code?: number }).code === 503
  } finally {
    action.value = undefined
  }
}

async function save() {
  if (action.value) return
  const settings = draft()
  if (!settings) return
  action.value = 'save'
  try {
    apply((await adminApi.saveSmtpSettings(settings)).data)
    ElMessage.success('SMTP 配置已保存并生效')
  } catch {
    // The request interceptor displays the service error.
  } finally {
    action.value = undefined
  }
}

async function testConnection() {
  if (action.value) return
  const settings = draft()
  if (!settings) return
  action.value = 'test'
  try {
    await adminApi.testSmtpConnection(settings)
    ElMessage.success('SMTP 连接成功')
  } catch {
    // The request interceptor displays the service error.
  } finally {
    action.value = undefined
  }
}

async function clearSettings() {
  if (action.value) return
  action.value = 'clear'
  try {
    await ElMessageBox.confirm('清除后将暂停发送验证码邮件，重新配置 SMTP 后恢复。',
      '清除 SMTP 配置', { confirmButtonText: '清除', cancelButtonText: '取消' })
    apply((await adminApi.clearSmtpSettings()).data)
    ElMessage.success('SMTP 配置已清除')
  } catch {
    // The request interceptor displays any service error.
  } finally {
    action.value = undefined
  }
}

onMounted(load)
</script>

<style scoped>
.smtp-fields {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 228px), 1fr));
  column-gap: 16px;
  max-width: 960px;
}
.smtp-fields .el-input-number { width: 100%; }
</style>

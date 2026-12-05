<template>
  <el-dialog v-model="open" :title="messageId ? '举报消息' : '举报频道'" width="min(440px, 92vw)" append-to-body @open="reset">
    <el-form label-position="top" @submit.prevent="submit">
      <el-form-item label="举报原因">
        <el-select v-model="reason" aria-label="举报原因" placeholder="请选择">
          <el-option v-for="item in reportReasons" :key="item.value" v-bind="item" />
        </el-select>
      </el-form-item>
      <el-form-item label="说明（选填）">
        <el-input v-model="explanation" aria-label="举报说明" type="textarea" :rows="4" maxlength="500" show-word-limit />
      </el-form-item>
      <el-button native-type="submit" type="primary" :loading="saving" :disabled="!reason">提交举报</el-button>
    </el-form>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/utils/request'
import { reportReasons } from '@/utils/channelReports'
import { desktopId } from '@/utils/desktop'

const props = defineProps<{ channelId: number; messageId?: number }>()
const open = defineModel<boolean>({ required: true })
const reason = ref('')
const explanation = ref('')
const saving = ref(false)
let attempt: { signature: string; key: string } | undefined

function reset() {
  reason.value = ''
  explanation.value = ''
  attempt = undefined
}

async function submit() {
  if (!reason.value || saving.value) return
  const data = { messageId: props.messageId, reason: reason.value, explanation: explanation.value.trim() }
  const signature = JSON.stringify(data)
  if (!attempt || attempt.signature !== signature) attempt = { signature, key: desktopId() }
  saving.value = true
  try {
    await request.post(`/channel/${props.channelId}/reports`, { ...data, requestId: attempt.key })
    open.value = false
    ElMessage.success('举报已提交，可在「我的举报」查看进度')
  } catch { /* 请求层提示。 */ }
  finally { saving.value = false }
}
</script>

<template>
  <el-dialog :model-value="modelValue" title="举报贴纸" width="min(440px, 94vw)" append-to-body @update:model-value="$emit('update:modelValue', $event)">
    <el-form label-position="top" @submit.prevent>
      <el-form-item label="举报原因">
        <el-select v-model="reason" aria-label="举报原因">
          <el-option value="COPYRIGHT" label="版权问题" />
          <el-option value="CONTENT" label="内容违规" />
          <el-option value="OTHER" label="其他" />
        </el-select>
      </el-form-item>
      <el-form-item label="补充说明">
        <el-input v-model="detail" type="textarea" aria-label="补充说明" maxlength="200" show-word-limit />
      </el-form-item>
    </el-form>
    <p v-if="error" class="sticker-error" role="alert">{{ error }}</p>
    <template #footer>
      <el-button @click="$emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="busy" @click="submit">提交举报</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { stickerApi, stickerError } from '@/api/sticker'
const props = defineProps<{ modelValue: boolean; pack?: number; conversation?: number; message?: number; ordinal?: number }>()
const emit = defineEmits<{ 'update:modelValue': [boolean] }>()
const reason = ref('COPYRIGHT'), detail = ref(''), error = ref(''), busy = ref(false)
watch(() => props.modelValue, open => { if (open) { reason.value = 'COPYRIGHT'; detail.value = ''; error.value = '' } })
async function submit() {
  if (busy.value) return
  busy.value = true
  try {
    const report = { reason: reason.value, detail: detail.value }
    if (props.conversation && props.message) await stickerApi.reportMessage(props.conversation, props.message, props.ordinal || 0, report)
    else if (props.pack) await stickerApi.reportPack(props.pack, report)
    ElMessage.success('举报已提交')
    emit('update:modelValue', false)
  } catch (e) { error.value = stickerError(e) } finally { busy.value = false }
}
</script>

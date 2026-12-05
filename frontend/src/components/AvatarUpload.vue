<template>
  <span>
    <input ref="picker" type="file" accept="image/png,image/jpeg,image/webp" hidden @change="choose" />
    <el-button size="small" :loading="busy" @click="picker?.click()">更换头像</el-button>
  </span>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { isAxiosError } from 'axios'
import request from '@/utils/request'

const props = defineProps<{
  targetId: number
  save: (id: number, url: string) => Promise<unknown>
}>()
const picker = ref<HTMLInputElement>()
const busy = ref(false)

function errorMessage(error: unknown) {
  const result: unknown = isAxiosError(error) ? error.response?.data : error
  return result && typeof result === 'object' && 'msg' in result && typeof result.msg === 'string'
    ? result.msg : '头像上传失败，请稍后重试'
}

async function choose(event: Event) {
  const input = event.currentTarget as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  const accountId = localStorage.getItem('userId')
  if (!file || busy.value || !accountId) return
  if (!file.size || file.size > 5 * 1024 * 1024) {
    ElMessage.warning('请选择 5 MB 以内的图片')
    return
  }

  const { targetId, save } = props
  const form = new FormData()
  form.append('file', file)
  busy.value = true
  try {
    const response = await request.post('/upload/avatar', form, { accountId, silent: true })
    if (localStorage.getItem('userId') === accountId) {
      await save(targetId, response.data.url).then(() => {
        if (localStorage.getItem('userId') === accountId) ElMessage.success('头像已更新')
      }, () => { /* 保存失败由请求层提示。 */ })
    }
  } catch (error) {
    if (localStorage.getItem('userId') === accountId) {
      ElMessage.error(errorMessage(error))
    }
  } finally {
    busy.value = false
  }
}
</script>

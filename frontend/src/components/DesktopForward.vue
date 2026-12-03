<template>
  <el-dialog v-model="visible" :title="messages.length > 1 ? '转发选中消息' : '转发消息'" width="min(520px, 95vw)" append-to-body>
    <el-select v-model="target" placeholder="选择接收会话" aria-label="接收会话" filterable class="target">
      <el-option v-for="c in conversations.conversations" :key="c.id" :label="conversationTitle(c)" :value="c.id" />
    </el-select>
    <el-button v-if="!conversations.conversations.some(c => c.type === 'SELF')" link @click="chooseSelf">传给自己</el-button>
    <el-radio-group v-if="messages.length > 1" v-model="mode" aria-label="转发方式">
      <el-radio label="INDIVIDUAL">逐条转发</el-radio><el-radio label="MERGED">合并转发</el-radio>
    </el-radio-group>
    <ol class="message-preview">
      <li v-for="message in sorted" :key="message.id">{{ message.content.slice(0, 120) }}</li>
    </ol>
    <p>转发成功后的副本会留在接收会话。</p>
    <template #footer><el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :disabled="!target || !messages.length" :loading="sending" @click="send">确认转发</el-button></template>
  </el-dialog>
</template>
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useConversationStore } from '@/stores/conversation'
import { conversationTitle, desktopId } from '@/utils/desktop'
import request from '@/utils/request'
import type { Message } from '@/types'
const props = defineProps<{ modelValue: boolean; conversationId: number; messages: Message[] }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; sent: [] }>()
const visible = computed({ get: () => props.modelValue, set: value => emit('update:modelValue', value) })
const conversations = useConversationStore()
const sorted = computed(() => [...props.messages].sort((a, b) => a.id - b.id))
const target = ref<number>()
const mode = ref('INDIVIDUAL')
const sending = ref(false)
let id = ''
watch(visible, open => { if (open) { target.value = undefined; mode.value = 'INDIVIDUAL'; id = desktopId() } })
watch([target, mode], () => { id = desktopId() })
async function chooseSelf() { target.value = (await conversations.openSelf()).id }
async function send() {
  sending.value = true
  try {
    await request.post('/desktop/forward', { sourceConversationId: props.conversationId, targetConversationId: target.value,
      messageIds: sorted.value.map(message => message.id), mode: mode.value, requestId: id })
    ElMessage.success('已转发')
    visible.value = false
    emit('sent')
  } catch { /* 请求层提示 */ }
  finally { sending.value = false }
}
</script>
<style scoped>
.target { width:100%; margin-bottom:8px }
.message-preview { max-height:160px; overflow:auto; overflow-wrap:anywhere }
</style>

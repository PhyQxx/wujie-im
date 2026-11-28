<template>
  <el-dialog v-model="visible" title="搜索全部聊天" width="720px">
    <el-form @submit.prevent="search(false)">
      <el-input v-model="keyword" placeholder="关键词" clearable />
      <div class="filters">
        <el-input-number v-model="senderId" :min="1" placeholder="发送人 ID" />
        <el-select v-model="contentType" clearable placeholder="消息类型"><el-option v-for="type in ['TEXT','IMAGE','FILE','MIXED','AI','CODE']" :key="type" :value="type" :label="type" /></el-select>
        <el-date-picker v-model="dates" type="datetimerange" start-placeholder="开始时间" end-placeholder="结束时间" value-format="YYYY-MM-DDTHH:mm:ss" />
        <el-button type="primary" :loading="loading" @click="search(false)">搜索</el-button>
      </div>
    </el-form>
    <el-empty v-if="searched && !results.length && !loading" description="没有匹配的消息" />
    <div v-for="message in results" :key="`${message.conversationId}:${message.id}`" class="search-result">
      <small>{{ formatMessageTime(message.createTime) }} · 发送人 {{ message.senderId }}</small>
      <p>{{ message.content }}</p>
      <el-button size="small" @click="openMessage(message)">定位消息</el-button>
    </div>
    <el-button v-if="hasMore" :loading="loading" @click="search(true)">加载更多</el-button>
  </el-dialog>
</template>
<script setup lang="ts">
import { ref, nextTick } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/utils/request'
import { formatMessageTime } from '@/utils/messageTime'
import { useConversationStore } from '@/stores/conversation'
import { useMessageStore } from '@/stores/message'
import type { Message } from '@/types'
const visible = ref(false), loading = ref(false), searched = ref(false), hasMore = ref(false)
const keyword = ref(''), contentType = ref(''), senderId = ref<number>(), dates = ref<string[]>([])
const results = ref<Message[]>([])
let activeFilters: Record<string, unknown> = {}
defineExpose({ open: () => { visible.value = true } })
async function search(more: boolean) {
  if (loading.value) return
  loading.value = true
  if (!more) { activeFilters = { keyword: keyword.value, senderId: senderId.value, contentType: contentType.value, from: dates.value?.[0], until: dates.value?.[1] }; results.value = [] }
  try {
    const response = await request.get('/message/search-all', { params: { ...activeFilters, beforeId: more ? results.value.at(-1)?.id : undefined } })
    const rows = response.data || []
    results.value = more ? [...results.value, ...rows] : rows
    hasMore.value = rows.length === 50; searched.value = true
  } finally { loading.value = false }
}
async function openMessage(message: Message) {
  const store = useConversationStore()
  const conversation = store.conversations.find(c => c.id === message.conversationId)
  if (!conversation) { ElMessage.warning('来源会话不可用，请刷新会话列表'); return }
  store.setCurrentConversation(conversation)
  await nextTick()
  await useMessageStore().focusMessage(conversation.id, Number(message.id))
  visible.value = false
}
</script>
<style scoped>
.filters { display:flex; flex-wrap:wrap; gap:8px; margin:12px 0; }
.filters .el-select { width:140px; }
.search-result { padding:12px 0; border-bottom:1px solid #e5e7eb; }
.search-result p { white-space:pre-wrap; overflow-wrap:anywhere; max-height:150px; overflow:auto; margin:8px 0; }
</style>

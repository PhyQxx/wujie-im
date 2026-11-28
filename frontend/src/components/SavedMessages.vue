<template>
  <el-dialog v-model="visible" title="收藏与待办" width="640px" @open="syncPersonalChatState">
    <p v-if="chatStateWaitingForSync" class="hint" role="status">本机变更等待同步，连接恢复后会重试。</p>
    <el-empty v-if="!savedMessages.length" description="在消息下方点击收藏或待办即可添加" />
    <article v-for="item in savedMessages" :key="item.key" class="saved-item">
      <el-checkbox v-if="item.todo" :model-value="item.done" @change="setTaskDone(item.key, !!$event)">已完成</el-checkbox>
      <el-tag v-else size="small">收藏</el-tag>
      <p :class="{ completed: item.done }">{{ item.message.content }}</p>
      <small>{{ formatMessageTime(item.message.createTime) }}</small>
      <div><el-button size="small" @click="openSource(item)">查看来源</el-button><el-button size="small" @click="removeSavedMessage(item.key)">移除</el-button></div>
    </article>
  </el-dialog>
</template>
<script setup lang="ts">
import { ref, nextTick } from 'vue'
import { ElMessage } from 'element-plus'
import { chatStateWaitingForSync, savedMessages, syncPersonalChatState, removeSavedMessage, setTaskDone, type SavedMessage } from '@/utils/personalChatState'
import { formatMessageTime } from '@/utils/messageTime'
import { useConversationStore } from '@/stores/conversation'
import { useMessageStore } from '@/stores/message'
const visible = ref(false)
defineExpose({ open: () => { visible.value = true } })
async function openSource(item: SavedMessage) {
  const conversations = useConversationStore()
  const conversation = conversations.conversations.find(c => c.id === item.conversationId)
  if (!conversation) { ElMessage.warning('来源会话已不在列表中'); return }
  // Let the conversation watcher finish its initial load before requesting the source window.
  conversations.setCurrentConversation(conversation)
  await nextTick()
  await useMessageStore().focusMessage(item.conversationId, Number(item.message.id))
  visible.value = false
  await nextTick()
  document.getElementById(`msg-${item.message.id}`)?.scrollIntoView({ block: 'center' })
}
</script>
<style scoped>
.saved-item { border-bottom: 1px solid #e5e7eb; padding: 16px 0; }
.saved-item p { white-space: pre-wrap; overflow-wrap: anywhere; max-height: 150px; overflow: auto; margin: 8px 0; }
.saved-item small, .hint { color: #6b7280; }
.saved-item div { margin-top: 8px; }
.completed { text-decoration: line-through; opacity: .6; }
</style>

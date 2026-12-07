<template>
  <section class="channel-history" aria-label="消息定位">
    <div class="history-controls">
      <el-button text type="primary" @click="emit('latest')">返回最新消息</el-button>
      <span v-if="loading" role="status">正在定位消息…</span>
      <span v-else-if="unavailable" role="status">消息不可查看</span>
    </div>
    <div v-if="!unavailable" class="history-list">
      <div v-for="message in messages" :key="message.id" class="history-item"
        :ref="element => { if (String(message.id) === messageId) anchor = element as HTMLElement }"
        :class="{ anchor: String(message.id) === messageId }"
        :tabindex="String(message.id) === messageId ? -1 : undefined">
        <MessageBubble :message="message" :is-mine="Number(message.senderId) === myUserId" :stream="stream"
          :channel-conversation-id="channel.conversationId" history-only can-report can-open-topic
          @report="emit('report', message.id)" @topic="emit('topic', message.id)" @source="id => emit('source', id)" />
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref, watchEffect } from 'vue'
import request from '@/utils/request'
import wsClient from '@/utils/websocket'
import { useChannelStore } from '@/stores/channel'
import type { ChannelSummary, Message } from '@/types'
import MessageBubble from './MessageBubble.vue'

const props = defineProps<{ channel: ChannelSummary; messageId: string }>()
const emit = defineEmits<{ latest: []; report: [messageId: number]; topic: [messageId: number]; source: [messageId: number] }>()
const channelStore = useChannelStore()
const myUserId = Number(localStorage.getItem('userId'))
const messages = ref<Message[]>([])
const loading = ref(true)
const unavailable = ref(false)
const stream = ref<'BROADCAST' | 'DISCUSSION'>()
let anchor: HTMLElement | undefined
const controller = new AbortController()
const recalled = new Set<string>()
let historyCutoff = 0

function removeRecalled(data: { messageId?: number | string; channelId?: number | string }) {
  if (!data?.messageId || (data.channelId && String(data.channelId) !== String(props.channel.id))) return
  const id = String(data.messageId)
  recalled.add(id)
  if (id === props.messageId) {
    unavailable.value = true
    messages.value = []
    return
  }
  messages.value = messages.value.filter(row => String(row.id) !== id)
  for (const message of messages.value) {
    if (String(message.replyId) === id) message.replyContent = undefined
  }
}

function applyHistoryCutoff(data: { conversationId?: number; historyClearedThrough?: number }) {
  if (Number(data.conversationId) !== Number(props.channel.conversationId)) return
  historyCutoff = Math.max(historyCutoff, Number(data.historyClearedThrough) || 0)
  if (Number(props.messageId) <= historyCutoff) {
    unavailable.value = true
    messages.value = []
    return
  }
  messages.value = messages.value.filter(row => row.id > historyCutoff)
  for (const message of messages.value) {
    if (message.replyId && message.replyId <= historyCutoff) message.replyContent = undefined
  }
}

onMounted(() => {
  wsClient.on('message_recalled', removeRecalled)
  wsClient.on('conversation_visibility_changed', applyHistoryCutoff)
  void load()
})
onBeforeUnmount(() => {
  controller.abort()
  wsClient.off('message_recalled', removeRecalled)
  wsClient.off('conversation_visibility_changed', applyHistoryCutoff)
})

watchEffect(() => {
  for (const message of messages.value) {
    if (String(message.contentType || '').toUpperCase() === 'SYSTEM') continue
    const member = channelStore.members.find(row => Number(row.userId) === Number(message.senderId))
    if (member) message.senderName = member.nickname || member.username
  }
})

async function load() {
  try {
    const { data } = await request.get(`/channel/${props.channel.id}/context/${props.messageId}`, {
      silent: true, signal: controller.signal
    })
    if (controller.signal.aborted || unavailable.value) return
    const rows = (data.messages as Message[]).filter(row => row.id > historyCutoff && !recalled.has(String(row.id)))
    const anchorStream = rows.find(row => String(row.id) === props.messageId)?.stream
    if (anchorStream !== 'BROADCAST' && anchorStream !== 'DISCUSSION') {
      unavailable.value = true
      return
    }
    for (const message of rows) {
      if (message.replyId && (message.replyId <= historyCutoff || recalled.has(String(message.replyId)))) message.replyContent = undefined
    }
    stream.value = anchorStream
    channelStore.activeTab = anchorStream === 'BROADCAST' ? 'broadcast' : 'discussion'
    messages.value = rows
    await nextTick()
    anchor?.scrollIntoView({ block: 'center' })
    anchor?.focus({ preventScroll: true })
  } catch {
    if (!controller.signal.aborted) unavailable.value = true
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.channel-history { flex: 1; min-height: 0; display: flex; flex-direction: column; }
.history-controls { display: flex; gap: 8px; align-items: center; border-bottom: 1px solid var(--el-border-color-light); }
.history-list { flex: 1; overflow: auto; padding: 12px; display: flex; flex-direction: column; gap: 12px; }
.history-item { display: flex; flex-direction: column; }
.anchor { background: var(--el-color-primary-light-9); outline: 2px solid var(--el-color-primary-light-5); border-radius: 6px; }
</style>

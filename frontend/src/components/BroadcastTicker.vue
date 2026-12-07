<template>
  <button v-if="current" type="button" class="broadcast-ticker" aria-label="查看频道广播"
    @click="openDrawer" @mouseenter="paused = true" @mouseleave="paused = false">
    <AppIcon name="megaphone" :size="14" class="ticker-icon" />
    <Transition name="ticker-fade" mode="out-in">
      <span class="ticker-text" :key="current.id">{{ displayText(current) }}</span>
    </Transition>
    <span class="ticker-action">广播</span>
  </button>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useChannelStore } from '@/stores/channel'
import AppIcon from './AppIcon.vue'
import type { Message } from '@/types'

const channelStore = useChannelStore()
const channel = computed(() => channelStore.currentChannel)
const tickerMessages = computed(() => {
  const list = channel.value ? channelStore.broadcastMessages[channel.value.id] || [] : []
  return list.filter(m => !m.recall && String(m.contentType || '').toUpperCase() !== 'SYSTEM')
})
// index=-1 表示从最新一条开始，向前循环
const index = ref(-1)
const current = computed(() => {
  const len = tickerMessages.value.length
  if (!len) return undefined
  return tickerMessages.value[((index.value % len) + len) % len]
})
const paused = ref(false)
let timer: ReturnType<typeof setInterval> | undefined

const CONTENT_PLACEHOLDERS: Record<string, string> = {
  IMAGE: '[图片]', FILE: '[文件]', CODE: '[代码]', STICKER: '[贴纸]'
}

function displayText(message: Message) {
  const placeholder = CONTENT_PLACEHOLDERS[String(message.contentType || '').toUpperCase()]
  return placeholder || message.content || '[消息]'
}

function rotate() {
  if (paused.value || tickerMessages.value.length < 2) return
  index.value += 1
}

function openDrawer() {
  channelStore.openBroadcastDrawer()
}

onMounted(() => {
  timer = setInterval(rotate, 4000)
})

onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
})
</script>

<style scoped>
.broadcast-ticker {
  display: flex; align-items: center; gap: 8px; max-width: min(520px, 86%);
  padding: 7px 14px; border: 1px solid var(--border); border-radius: 999px;
  background: color-mix(in srgb, var(--surface-1) 88%, transparent);
  backdrop-filter: blur(6px); box-shadow: 0 4px 14px rgba(15, 23, 42, 0.10);
  cursor: pointer; font-family: inherit; transition: box-shadow 0.15s, border-color 0.15s;
}
.broadcast-ticker:hover { border-color: var(--primary); box-shadow: 0 6px 18px rgba(79, 70, 229, 0.18); }
.ticker-icon { flex-shrink: 0; }
.ticker-text {
  flex: 1; min-width: 0; font-size: 12px; color: var(--text-primary);
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap; text-align: left;
}
.ticker-action { flex-shrink: 0; font-size: 11px; font-weight: 600; color: var(--primary); }
.ticker-fade-enter-active, .ticker-fade-leave-active { transition: opacity 0.35s ease; }
.ticker-fade-enter-from, .ticker-fade-leave-to { opacity: 0; }
</style>

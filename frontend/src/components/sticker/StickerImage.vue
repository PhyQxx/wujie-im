<template>
  <span ref="holder" class="sticker-image" :class="{ 'sticker-image-error': message }">
    <img v-if="source" :src="source" :alt="alt" draggable="false" />
    <template v-else-if="message">
      <span v-if="showError">{{ message }}</span>
      <span v-else role="img" :aria-label="alt">—</span>
    </template>
    <span v-else class="sticker-image-loading" aria-hidden="true"></span>
  </span>
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { stickerApi } from '@/api/sticker'
import { useStickerStore } from '@/stores/sticker'

const props = withDefaults(defineProps<{ path: string; alt: string; live?: boolean; showError?: boolean }>(), { live: false })
const holder = ref<HTMLElement>()
const source = ref('')
const message = ref('')
const store = useStickerStore()
let observer: IntersectionObserver | undefined
let controller: AbortController | undefined
let interval: ReturnType<typeof setInterval> | undefined
let visible = false

function release() {
  if (source.value) URL.revokeObjectURL(source.value)
  source.value = ''
}

async function load() {
  controller?.abort()
  if (!props.path || !visible) return
  const current = new AbortController()
  controller = current
  try {
    const blob = await stickerApi.blob(props.path, current.signal)
    if (current.signal.aborted) return
    if (!blob.type.startsWith('image/')) throw new Error('Unexpected sticker media')
    release()
    source.value = URL.createObjectURL(blob)
    message.value = ''
  } catch (error) {
    if (current.signal.aborted) return
    const unavailable = [403, 404].includes(Number((error as { code?: number })?.code))
    if (unavailable) release()
    if (!source.value) message.value = unavailable ? '该贴纸暂不可显示' : '贴纸加载失败'
  }
}

onMounted(() => {
  if ('IntersectionObserver' in window) {
    observer = new IntersectionObserver(([entry]) => {
      visible = entry.isIntersecting
      if (visible && (!source.value || props.live)) void load()
    }, { rootMargin: '120px' })
    if (holder.value) observer.observe(holder.value)
  } else {
    visible = true
    void load()
  }
  if (props.live) interval = setInterval(() => { if (!document.hidden) void load() }, 30000)
})
watch(() => props.path, () => { release(); message.value = ''; void load() })
watch(() => store.change, () => { if (props.live) void load() })
onUnmounted(() => {
  observer?.disconnect()
  controller?.abort()
  if (interval) clearInterval(interval)
  release()
})
</script>

<style scoped>
.sticker-image { display:inline-grid; place-items:center; width:100%; height:100%; overflow:hidden; vertical-align:middle; }
img { width:100%; height:100%; min-height:0; display:block; object-fit:contain; }
.sticker-image-loading { width:55%; height:55%; border-radius:15%; background:currentColor; opacity:.07; }
.sticker-image-error { font-size:12px; text-align:center; color:var(--text-secondary,#6b7280); }
</style>

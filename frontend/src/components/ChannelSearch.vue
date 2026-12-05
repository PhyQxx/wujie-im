<template>
  <el-dialog v-model="open" title="搜索频道消息" width="min(620px, calc(100vw - 24px))"
    append-to-body @opened="input?.focus()">
    <form class="channel-search-controls" @submit.prevent="search()">
      <el-input ref="input" v-model="keyword" maxlength="160" aria-label="搜索关键词" placeholder="搜索关键词" clearable />
      <el-select v-model="stream" aria-label="消息范围">
        <el-option label="全部消息" value="" />
        <el-option label="广播" value="BROADCAST" />
        <el-option label="讨论" value="DISCUSSION" />
      </el-select>
      <el-button native-type="submit" type="primary" :disabled="!keyword.trim()" :loading="loading">搜索</el-button>
    </form>
    <p v-if="failed" role="status">搜索失败，请重试。</p>
    <p v-else-if="searched && !items.length" role="status">没有匹配的消息</p>
    <ul v-if="items.length" class="channel-search-results" aria-label="搜索结果">
      <li v-for="item in items" :key="item.id">
        <button type="button" @click="item.messageId && emit('locate', item.messageId)">
          <small>{{ item.stream === 'BROADCAST' ? '广播' : '讨论' }} · {{ item.sender }} · {{ formatMessageTime(item.time) }}</small>
          <span>{{ item.preview }}</span>
        </button>
      </li>
    </ul>
    <el-button v-if="cursor" :loading="loading" @click="search(cursor)">加载更多</el-button>
  </el-dialog>
</template>

<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import request from '@/utils/request'
import { formatMessageTime } from '@/utils/messageTime'
import type { SearchRow } from '@/utils/desktop'

const props = defineProps<{ channelId: number }>()
const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ locate: [messageId: string] }>()
const input = ref<{ focus: () => void }>()
const keyword = ref('')
const stream = ref('')
const items = ref<SearchRow[]>([])
const cursor = ref<string>()
const loading = ref(false)
const searched = ref(false)
const failed = ref(false)
let pending: AbortController | undefined

function cancel() {
  pending?.abort()
  pending = undefined
  loading.value = false
}

watch([keyword, stream], () => {
  cancel()
  items.value = []
  cursor.value = undefined
  searched.value = false
  failed.value = false
})
watch(open, value => { if (!value) cancel() })
onBeforeUnmount(cancel)

async function search(nextCursor?: string) {
  const term = keyword.value.trim()
  if (!term) return
  cancel()
  const controller = new AbortController()
  pending = controller
  loading.value = true
  failed.value = false
  try {
    const { data } = await request.get(`/channel/${props.channelId}/search`, {
      silent: true, signal: controller.signal, params: { keyword: term, stream: stream.value || undefined, cursor: nextCursor }
    })
    if (pending !== controller) return
    items.value = nextCursor ? items.value.concat(data.items) : data.items
    cursor.value = data.nextCursor || undefined
    searched.value = true
  } catch {
    if (pending === controller) failed.value = true
  } finally {
    if (pending === controller) cancel()
  }
}
</script>

<style scoped>
.channel-search-controls { display: flex; flex-wrap: wrap; gap: 8px; }
.channel-search-controls .el-input { flex: 1 1 180px; }
.channel-search-controls .el-select { width: 122px; }
.channel-search-results { max-height: min(54vh, 480px); overflow: auto; padding: 0; list-style: none; }
.channel-search-results button { width: 100%; display: grid; gap: 4px; text-align: left; padding: 10px; border: 0; border-bottom: 1px solid var(--el-border-color); background: transparent; color: inherit; cursor: pointer; overflow-wrap: anywhere; }
.channel-search-results button:hover, .channel-search-results button:focus-visible { background: var(--el-fill-color-light); }
.channel-search-results small { color: var(--el-text-color-secondary); }
</style>

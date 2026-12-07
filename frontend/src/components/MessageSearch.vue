<template>
  <el-dialog v-model="visible" title="搜索全部聊天" width="min(1000px, calc(100vw - 32px))"
    class="search-dialog" modal-class="search-dialog-overlay" align-center append-to-body @opened="searchInput?.focus()">
    <el-form @submit.prevent="search">
      <el-input ref="searchInput" v-model="keyword" placeholder="关键词" clearable />
      <div class="filters">
        <el-input-number v-model="senderId" :min="1" placeholder="发送人 ID" />
        <el-select v-model="contentType" clearable placeholder="消息类型"><el-option v-for="type in ['TEXT','IMAGE','FILE','MIXED','AI','CODE','STICKER']" :key="type" :value="type" :label="type==='STICKER'?'贴纸':type" /></el-select>
        <el-date-picker v-model="dates" type="datetimerange" start-placeholder="开始时间" end-placeholder="结束时间" value-format="YYYY-MM-DDTHH:mm:ss" />
        <el-button type="primary" :loading="loading" native-type="submit">搜索</el-button>
      </div>
    </el-form>
    <div ref="resultsArea" class="search-results" aria-label="搜索结果" role="region" tabindex="0">
      <el-empty v-if="searched && !results.length && !loading" description="没有匹配的消息" />
      <div v-for="message in results" :key="`${message.conversationId}:${message.id}`" class="search-result">
        <small>{{ formatMessageTime(message.createTime) }} · 发送人 {{ message.senderId }}</small>
        <p>{{ message.content }}</p>
        <el-button size="small" @click="openMessage(message)">定位消息</el-button>
      </div>
    </div>
    <template v-if="results.length" #footer>
      <nav class="search-pager" aria-label="搜索结果分页">
        <el-button :disabled="pageIndex === 0 || loading" @click="selectPage(pageIndex - 1)">上一页</el-button>
        <span aria-live="polite">第 {{ pageIndex + 1 }} 页</span>
        <el-button :disabled="!canGoNext" :loading="loading" @click="nextPage">下一页</el-button>
      </nav>
    </template>
  </el-dialog>
</template>
<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import request from '@/utils/request'
import { formatMessageTime } from '@/utils/messageTime'
import { navigateMessage, panels } from '@/utils/desktop'
import type { Message } from '@/types'
const router = useRouter()
const visible = computed({
  get: () => panels.value === 'search',
  set: open => { if (!open && panels.value === 'search') panels.value = null }
})
const searchInput = ref<{ focus: () => void }>()
const resultsArea = ref<HTMLElement>()
const loading = ref(false), searched = ref(false), hasMore = ref(false)
const keyword = ref(''), contentType = ref(''), senderId = ref<number>(), dates = ref<string[]>([])
const pages = ref<Message[][]>([])
const pageIndex = ref(0)
const results = computed(() => pages.value[pageIndex.value] || [])
const canGoNext = computed(() => pageIndex.value + 1 < pages.value.length || hasMore.value)
let activeFilters: Record<string, unknown> = {}

function selectPage(index: number) {
  pageIndex.value = index
  if (resultsArea.value) resultsArea.value.scrollTop = 0
}

async function fetchPage(beforeId?: number): Promise<Message[]> {
  const response = await request.get('/message/search-all', { params: { ...activeFilters, beforeId } })
  return response.data || []
}

async function search() {
  if (loading.value) return
  activeFilters = {
    keyword: keyword.value, senderId: senderId.value, contentType: contentType.value,
    from: dates.value?.[0], until: dates.value?.[1]
  }
  loading.value = true
  searched.value = false
  hasMore.value = false
  pages.value = []
  selectPage(0)
  try {
    const rows = await fetchPage()
    pages.value = [rows]
    hasMore.value = rows.length === 50
    searched.value = true
  } catch { /* 请求层显示错误 */ }
  finally { loading.value = false }
}

async function nextPage() {
  if (loading.value || !canGoNext.value) return
  const index = pageIndex.value + 1
  if (index < pages.value.length) {
    selectPage(index)
    return
  }
  loading.value = true
  try {
    const rows = await fetchPage(results.value[results.value.length - 1]?.id)
    hasMore.value = rows.length === 50
    if (rows.length) {
      pages.value.push(rows)
      selectPage(index)
    }
  } catch { /* 请求层显示错误，保留当前页以便重试 */ }
  finally { loading.value = false }
}
async function openMessage(message: Message) {
  await navigateMessage(router, message.conversationId, message.id)
  visible.value = false
}
</script>
<style scoped>
.filters { display:flex; flex-wrap:wrap; gap:8px; margin:12px 0; }
.filters .el-select { width:140px; }
.filters :deep(.el-date-editor) { flex:1 1 340px; }
.search-result { padding:12px 0; border-bottom:1px solid var(--border); }
.search-result p { white-space:pre-wrap; overflow-wrap:anywhere; margin:8px 0; }
</style>

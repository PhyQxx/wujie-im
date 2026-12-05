<template>
  <el-dialog v-model="visible" title="搜索聊天" width="min(1000px, calc(100vw - 32px))"
    class="search-dialog" modal-class="search-dialog-overlay" align-center append-to-body @opened="searchInput?.focus()">
    <el-form @submit.prevent="run(false)">
      <el-input ref="searchInput" v-model="keyword" aria-label="搜索关键词" placeholder="搜索关键词" clearable
        @keydown.up.prevent="move(-1)" @keydown.down.prevent="move(1)" @keydown.enter="activate" />
      <div class="controls">
        <el-select v-model="category" aria-label="搜索分类">
          <el-option v-for="tab in tabs" :key="tab.value" :label="tab.label" :value="tab.value" />
        </el-select>
        <el-select v-if="isHistory" v-model="scope" aria-label="会话范围" filterable clearable placeholder="全部会话">
          <el-option v-for="c in conversations.conversations" :key="c.id" :value="c.id" :label="conversationTitle(c)" />
        </el-select>
        <el-select v-if="category === 'MESSAGE'" v-model="sender" aria-label="发送人" filterable clearable placeholder="发送人">
          <el-option v-for="person in people" :key="person.id" :value="person.id" :label="person.label" />
        </el-select>
        <el-select v-if="category === 'MESSAGE'" v-model="kind" aria-label="消息类型" placeholder="全部消息类型" clearable>
          <el-option label="文字" value="TEXT" /><el-option label="图片" value="IMAGE" /><el-option label="文件" value="FILE" />
          <el-option label="图文" value="MIXED" /><el-option label="贴纸" value="STICKER" /><el-option label="AI" value="AI" />
        </el-select>
        <el-select v-if="category === 'ASSET'" v-model="kind" aria-label="资料类型" clearable placeholder="全部资料">
          <el-option label="文件" value="FILE" /><el-option label="图片" value="IMAGE" /><el-option label="链接" value="LINK" />
        </el-select>
        <el-button native-type="submit" type="primary" :loading="loading">搜索</el-button>
      </div>
      <div v-if="isHistory" class="controls">
        <el-date-picker v-model="dates" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" />
      </div>
    </el-form>
    <div ref="resultsArea" class="search-results" aria-label="搜索结果" role="region" tabindex="0">
      <div v-if="!keyword && !searched && recent.length" class="controls" aria-label="最近搜索">
        <el-button v-for="item in recent" :key="item" size="small" @click="keyword = item">{{ item }}</el-button>
        <el-button text @click="clearRecent">清空记录</el-button>
      </div>
      <p v-if="error" role="status">搜索失败。<el-button link @click="run(false)">重试</el-button></p>
      <p v-else-if="searched && !loading && !results.length" role="status">没有匹配的结果</p>
      <div v-for="group in groups" :key="group.category">
        <div v-if="category === 'ALL'" class="group-heading">
          <strong>{{ tabs.find(tab => tab.value === group.category)?.label }}</strong>
          <el-button link @click="category = group.category">查看全部</el-button>
        </div>
        <button v-for="row in group.items" :key="group.category + ':' + row.id" class="search-row"
          :class="{ active: selected === results.indexOf(row) }" @click="open(row)">
          <strong>{{ row.title }}</strong> <small>{{ [row.sender, row.time && formatMessageTime(row.time)].filter(Boolean).join(' · ') }}</small>
          <span v-if="row.preview">{{ row.preview }}</span>
        </button>
      </div>
    </div>
    <template v-if="category !== 'ALL' && results.length" #footer>
      <nav class="search-pager" aria-label="搜索结果分页">
        <el-button :disabled="pageIndex === 0 || loading" @click="selectPage(pageIndex - 1)">上一页</el-button>
        <span aria-live="polite">第 {{ pageIndex + 1 }} 页</span>
        <el-button :disabled="!canGoNext" :loading="loading" @click="run(true)">下一页</el-button>
      </nav>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useConversationStore } from '@/stores/conversation'
import { useUserStore } from '@/stores/user'
import type { User } from '@/types'
import request from '@/utils/request'
import { conversationTitle, navigateMessage, panels, searchScope, type SearchRow } from '@/utils/desktop'
import { formatMessageTime } from '@/utils/messageTime'

const tabs = [
  { label: '全部', value: 'ALL' }, { label: '会话', value: 'CONVERSATION' }, { label: '联系人', value: 'CONTACT' },
  { label: '消息', value: 'MESSAGE' }, { label: '文件与资料', value: 'ASSET' }
]
const router = useRouter()
const conversations = useConversationStore()
const user = useUserStore()
const contacts = ref<User[]>([])
const groupUsers = ref<User[]>([])
const visible = computed({ get: () => panels.value === 'search', set: val => { if (!val) panels.value = null } })
const category = ref('ALL')
const keyword = ref('')
const searchInput = ref<{ focus: () => void }>()
const scope = ref<number>()
const sender = ref<number>()
const kind = ref('')
const dates = ref<string[]>()
const selected = ref(-1)
const resultsArea = ref<HTMLElement>()
type ResultGroup = { category: string; items: SearchRow[] }
const resultPages = ref<ResultGroup[][]>([])
const pageIndex = ref(0)
const groups = computed(() => resultPages.value[pageIndex.value] || [])
const results = computed(() => groups.value.flatMap(group => group.items))
const cursor = ref<string | null>(null)
const canGoNext = computed(() => pageIndex.value + 1 < resultPages.value.length || !!cursor.value)
const loading = ref(false)
const searched = ref(false)
const error = ref(false)
const recent = ref<string[]>([])
const isHistory = computed(() => ['MESSAGE','ASSET'].includes(category.value))
const people = computed(() => {
  const users = [...conversations.conversations.map(c => c.targetUser), ...contacts.value, ...groupUsers.value, user.currentUser].filter(c => !!c)
  return [...new Map(users.map(u => [u!.id, { id: u!.id, label: u!.nickname || u!.username }])).values()]
})
let groupRequest = 0
watch(() => conversations.conversations.find(c => c.id === scope.value), async c => {
  const version = ++groupRequest
  groupUsers.value = []
  if (c?.type !== 'GROUP') return
  try {
    const response = await request.get('/group/members/' + c.typeId, { silent: true })
    if (version === groupRequest) groupUsers.value = response.data.flatMap((member: { user?: User }) => member.user ? [member.user] : [])
  } catch { /* group may have become inaccessible */ }
})
let version = 0
let timer: ReturnType<typeof setTimeout> | undefined
let controller: AbortController | undefined
const recentKey = () => 'im:desktop-search:' + localStorage.getItem('userId')

watch(visible, open => {
  if (!open) { controller?.abort(); version++; loading.value = false; return }
  try { recent.value = JSON.parse(localStorage.getItem(recentKey()) || '[]') } catch { recent.value = [] }
  if (searchScope.value !== scope.value) {
    scope.value = searchScope.value
    category.value = scope.value ? 'MESSAGE' : 'ALL'
  }
  void conversations.fetchConversations().catch(() => {})
  const account = localStorage.getItem('userId')
  if (account) void request.get('/friend/list/' + account, { silent: true, accountId: account }).then(response => {
    if (account === localStorage.getItem('userId')) contacts.value = response.data.flatMap((row: { user?: User }) => row.user ? [row.user] : [])
  }).catch(() => {})
  if (keyword.value || scope.value) void run(false)
})
watch(category, () => { kind.value = ''; sender.value = undefined })
watch([keyword, category, scope, sender, kind, dates], () => {
  clearTimeout(timer)
  controller?.abort()
  version++
  resultPages.value = []
  cursor.value = null
  selectPage(0)
  searched.value = false
  loading.value = false
  error.value = false
  if (visible.value) timer = setTimeout(() => void run(false), 220)
})
function clearRecent() { recent.value = []; localStorage.removeItem(recentKey()) }
function move(delta: number) {
  const count = results.value.length
  if (count) selected.value = selected.value < 0 ? (delta > 0 ? 0 : count - 1) : (selected.value + delta + count) % count
}
function activate(event: KeyboardEvent) {
  if (event.isComposing || selected.value < 0 || !results.value[selected.value]) return
  event.preventDefault()
  void open(results.value[selected.value])
}
async function run(more: boolean) {
  if (!visible.value) return
  if (more) {
    if (loading.value || !canGoNext.value) return
    if (pageIndex.value + 1 < resultPages.value.length) {
      selectPage(pageIndex.value + 1)
      return
    }
  }
  clearTimeout(timer)
  controller?.abort()
  controller = new AbortController()
  const current = ++version
  const chosen = category.value
  const term = keyword.value.trim()
  if (!more) {
    cursor.value = null
    resultPages.value = []
    selectPage(0)
  }
  if (!term && !scope.value && chosen === 'ALL') { loading.value = false; searched.value = false; return }
  loading.value = true
  error.value = false
  const categories = chosen === 'ALL' ? tabs.slice(1).map(tab => tab.value) : [chosen]
  try {
    const pages = await Promise.all(categories.map(name => request.get('/desktop/search', { silent: true, signal: controller?.signal,
      params: { category: name, q: term, conversationId: isHistory.value ? scope.value : undefined,
        senderId: chosen === 'MESSAGE' ? sender.value : undefined, kind: isHistory.value ? kind.value : undefined,
        from: isHistory.value && dates.value?.[0] ? dates.value[0] + 'T00:00:00' : undefined,
        until: isHistory.value && dates.value?.[1] ? dates.value[1] + 'T23:59:59' : undefined,
        cursor: more ? cursor.value : undefined } })))
    if (current !== version) return
    const nextGroups = pages.map((page, i) => ({
      category: categories[i], items: chosen === 'ALL' ? page.data.items.slice(0, 4) : page.data.items
    })).filter(group => group.items.length)
    cursor.value = chosen === 'ALL' ? null : pages[0].data.nextCursor
    if (more && nextGroups.length) {
      resultPages.value.push(nextGroups)
      selectPage(pageIndex.value + 1)
    } else if (!more) {
      resultPages.value = [nextGroups]
    }
    searched.value = true
  } catch { if (current === version) error.value = true }
  finally { if (current === version) loading.value = false }
}
function selectPage(index: number) {
  pageIndex.value = index
  selected.value = -1
  if (resultsArea.value) resultsArea.value.scrollTop = 0
}

async function open(row: SearchRow) {
  const term = keyword.value.trim()
  if (term) {
    recent.value = [term, ...recent.value.filter(item => item !== term)].slice(0, 8)
    try { localStorage.setItem(recentKey(), JSON.stringify(recent.value)) } catch { /* quota */ }
  }
  if (row.channelId) {
    await router.push({ name: 'Channels', query: { channel: row.channelId, ...(row.messageId ? { message: row.messageId } : {}) } })
    visible.value = false
    return
  }
  let id = row.conversationId
  if (row.kind === 'CONTACT') {
    const response = await request.post('/conversation/single', { otherUserId: row.id })
    id = String(response.data.id)
  }
  if (id) {
    await navigateMessage(router, id, row.messageId || undefined)
    visible.value = false
  }
}
</script>

<style scoped>
.controls { display:flex; gap:8px; flex-wrap:wrap; margin:10px 0 }
.controls :deep(.el-select) { width:145px }
.group-heading { display:flex; justify-content:space-between; align-items:center; margin-top:12px }
.search-row { display:block; width:100%; padding:11px; text-align:left; background:transparent; border:0; border-bottom:1px solid var(--border); color:inherit; cursor:pointer }
.search-row:hover,.search-row.active,.search-row:focus-visible { background:var(--surface-2,#eef2ff) }
.search-row small { margin-left:6px; color:var(--text-secondary) }
.search-row span { display:block; overflow-wrap:anywhere; margin-top:3px }
</style>

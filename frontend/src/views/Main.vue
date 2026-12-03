<template>
  <div class="conversation-view" :class="{ 'mobile-chat-active': !!conversationStore.currentConversation }">
    <button class="mobile-back" @click="closeConversation">返回会话</button>
    <!-- 会话列表侧边栏 -->
    <div class="sidebar">
      <div class="sidebar-header">
        <h2>消息</h2>
      </div>
      <div class="sidebar-tabs">
        <button
          v-for="tab in tabs"
          :key="tab.key"
          class="sidebar-tab"
          :class="{ active: activeTab === tab.key }"
          @click="activeTab = tab.key"
        >
          {{ tab.label }}
        </button>
      </div>
      <div class="sidebar-search">
        <input type="text" v-model="searchKeyword" placeholder="按名称筛选会话" />
      </div>
      <div v-if="desktopAvailable && !conversationStore.conversations.some(c => c.type === 'SELF')" class="self-chat-action">
        <el-button size="small" @click="openSelf">传给自己</el-button>
      </div>
      <ConversationList :keyword="searchKeyword" :filter="activeTab" @select="selectConversation" @reopen="selectConversation" />
      <RecommendedGroups @create-group="showCreateGroup = true" />
    </div>

    <!-- 聊天主区 -->
    <ChatPanel ref="chatPanelRef" />

    <!-- 创建群组弹窗 -->
    <el-dialog v-model="showCreateGroup" title="创建群组" width="400px">
      <el-form :model="groupForm">
        <el-form-item label="群名称">
          <el-input v-model="groupForm.name" placeholder="请输入群名称" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showCreateGroup = false">取消</el-button>
        <el-button type="primary" @click="createGroup">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { desktopAvailable } from '@/utils/desktop'
import { useConversationStore } from '@/stores/conversation'
import { useGroupStore } from '@/stores/group'
import { useNotificationStore } from '@/stores/notification'
import { useMessageStore } from '@/stores/message'
import { ElMessage } from 'element-plus'
import ConversationList from '@/components/ConversationList.vue'
import RecommendedGroups from '@/components/RecommendedGroups.vue'
import ChatPanel from '@/components/ChatPanel.vue'
import { syncPersonalChatState } from '@/utils/personalChatState'
import type { Conversation } from '@/types'

const route = useRoute()
const router = useRouter()
const conversationStore = useConversationStore()
const groupStore = useGroupStore()
const notificationStore = useNotificationStore()
const messageStore = useMessageStore()

const chatPanelRef = ref()
const searchKeyword = ref('')
const activeTab = ref('all')
const showCreateGroup = ref(false)
const groupForm = ref({ name: '' })

const tabs = [
  { key: 'all', label: '全部' },
  { key: 'unread', label: '未读' },
  { key: 'group', label: '群聊' },
  { key: 'closed', label: '已关闭' }
]

let syncTimer: number | undefined
function refreshPersonalState() {
  if (document.visibilityState === 'visible') void syncPersonalChatState()
}

onMounted(async () => {
  refreshPersonalState()
  syncTimer = window.setInterval(refreshPersonalState, 30000)
  window.addEventListener('online', refreshPersonalState)
  document.addEventListener('visibilitychange', refreshPersonalState)
  await notificationStore.fetchNotifications()
  await conversationStore.fetchConversations()
  groupStore.fetchRecommendedGroups()
  messageStore.initWsListener()

  // 请求浏览器通知权限
  if ('Notification' in window && Notification.permission === 'default') {
    Notification.requestPermission()
  }
})

onUnmounted(() => {
  window.clearInterval(syncTimer)
  window.removeEventListener('online', refreshPersonalState)
  document.removeEventListener('visibilitychange', refreshPersonalState)
})

let navigationVersion = 0
watch(() => [route.query.conversation, route.query.message, desktopAvailable.value], async ([conversation, message]) => {
  const current = ++navigationVersion
  if (typeof conversation !== 'string') return
  try {
    if (!conversationStore.conversations.some(row => String(row.id) === conversation)) await conversationStore.fetchConversations()
    if (current !== navigationVersion) return
    const target = conversationStore.conversations.find(row => String(row.id) === conversation)
    if (!target) { ElMessage.warning('会话已不可查看'); return }
    const opened = target.visibility === 'CLOSED'
      ? await conversationStore.changeVisibility(target, 'OPEN') : target
    if (current !== navigationVersion) return
    if (target.visibility === 'CLOSED') activeTab.value = 'all'
    conversationStore.setCurrentConversation(opened, !message)
    if (typeof message === 'string') {
      await nextTick()
      await messageStore.focusMessage(target.id, message)
    }
  } catch { /* 请求层提示后端错误 */ }
}, { immediate: true })

async function selectConversation(conv: Conversation) {
  if (conv.visibility === 'CLOSED') {
    try {
      conv = await conversationStore.changeVisibility(conv, 'OPEN')
      activeTab.value = 'all'
    } catch {
      return
    }
  }
  if (route.query.conversation) await router.replace({ path: '/conversation' })
  const alreadySelected = conversationStore.currentConversation?.id === conv.id
  conversationStore.setCurrentConversation(conv)
  if (alreadySelected) void chatPanelRef.value?.scrollToBottom()
}

watch(() => conversationStore.currentConversation, (current, previous) => {
  if (!current && previous && route.query.conversation === String(previous.id)) {
    void router.replace({ path: '/conversation' })
  }
})

function closeConversation() {
  if (route.query.conversation) void router.replace({ path: '/conversation' })
  conversationStore.currentConversation = null
}

async function openSelf() {
  await selectConversation(await conversationStore.openSelf())
}

async function createGroup() {
  if (!groupForm.value.name.trim()) {
    ElMessage.warning('请输入群名称')
    return
  }
  await groupStore.createGroup(groupForm.value.name, [])
  ElMessage.success('群组创建成功')
  showCreateGroup.value = false
  groupForm.value.name = ''
}
</script>

<style scoped>
.self-chat-action { padding:4px 12px 10px }
.conversation-view {
  display: flex;
  flex: 1;
  overflow: hidden;
  background: var(--surface-1, #fff);
}
.sidebar {
  width: 280px;
  background: var(--surface-1, #fff);
  border-right: 1px solid var(--border, #E5E7EB);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  flex-shrink: 0;
}
.sidebar-header {
  padding: 12px 16px;
  border-bottom: 1px solid var(--border, #E5E7EB);
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.sidebar-header h2 { font-size: 15px; font-weight: 600; margin: 0; }
.add-btn {
  width: 28px;
  height: 28px;
  border: none;
  background: transparent;
  border-radius: 6px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--text-secondary, #6B7280);
  transition: all 0.15s;
}
.add-btn:hover { background: var(--surface-3, #F3F4F6); color: var(--primary, #4F46E5); }
.add-btn svg { width: 18px; height: 18px; }
.sidebar-tabs {
  display: flex;
  padding: 8px 12px;
  gap: 4px;
  border-bottom: 1px solid var(--border, #E5E7EB);
}
.sidebar-tab {
  flex: 1;
  padding: 6px 0;
  border: none;
  background: transparent;
  border-radius: 6px;
  font-size: 12px;
  font-weight: 500;
  color: var(--text-secondary, #6B7280);
  cursor: pointer;
  font-family: inherit;
  transition: all 0.15s;
  text-align: center;
}
.sidebar-tab.active { background: #4F46E5; color: white; }
.sidebar-tab:not(.active) { background: #F3F4F6; color: #6B7280; }
.sidebar-search {
  padding: 8px 12px;
  border-bottom: 1px solid var(--border, #E5E7EB);
}
.sidebar-search input {
  width: 100%;
  height: 32px;
  padding: 0 12px;
  border: 1px solid var(--border, #E5E7EB);
  border-radius: 8px;
  font-size: 12px;
  font-family: inherit;
  outline: none;
  background: var(--surface-2, #F9FAFB);
  color: var(--text-primary, #111827);
}
.sidebar-search input::placeholder { color: var(--text-secondary, #6B7280); }

.mobile-back { display: none; }
@media (max-width: 700px) {
  .conversation-view { position: relative; }
  .sidebar { width: 100%; }
  .conversation-view :deep(.chat-panel) { display: none; }
  .mobile-chat-active .sidebar { display: none; }
  .mobile-chat-active :deep(.chat-panel) { display: flex; padding-top: 34px; min-width: 0; }
  .mobile-chat-active .mobile-back { display: block; position: absolute; top: 4px; left: 12px; z-index: 3; border: 0; background: transparent; color: #4f46e5; padding: 6px; }
}
</style>

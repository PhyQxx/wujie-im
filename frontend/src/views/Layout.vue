<template>
  <div class="layout">
    <!-- 左侧导航栏 -->
    <div class="sidebar">
      <!-- Logo -->
      <div class="sidebar-logo">
        <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke="currentColor"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="1.5" d="M8 12h.01M12 12h.01M16 12h.01M21 12c0 4.418-4.03 8-9 8a9.863 9.863 0 01-4.255-.949L3 20l1.395-3.72C3.512 15.042 3 13.574 3 12c0-4.418 4.03-8 9-8s9 3.582 9 8z"></path></svg>
        <span>無界</span>
      </div>

      <!-- 导航菜单 -->
      <nav class="sidebar-nav">
        <div class="nav-section">
          <button type="button" class="nav-item desktop-nav" aria-label="搜索" aria-haspopup="dialog" @click="openDesktopSearch()">
            <SearchIcon aria-hidden="true" />
            <span>搜索</span>
          </button>
          <router-link :to="{ name: 'Announcement' }" class="nav-item" :class="{ active: isActive('/announcement') }"
            aria-label="公告消息" title="公告消息" :aria-description="unreadInboxCount ? unreadInboxCount + ' 条未读' : undefined">
            <Bell aria-hidden="true" />
            <span>公告消息</span>
            <el-badge v-if="unreadInboxCount" :value="unreadInboxCount" :max="UNREAD_DISPLAY_MAX" class="nav-badge" aria-hidden="true" />
          </router-link>
          <!-- 消息 -->
          <router-link to="/conversation" class="nav-item" :class="{ active: isActive('/conversation') }">
            <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke="currentColor"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="1.5" d="M8 12h.01M12 12h.01M16 12h.01M21 12c0 4.418-4.03 8-9 8a9.863 9.863 0 01-4.255-.949L3 20l1.395-3.72C3.512 15.042 3 13.574 3 12c0-4.418 4.03-8 9-8s9 3.582 9 8z"></path></svg>
            <span>消息</span>
          </router-link>
          <!-- 频道 -->
          <router-link to="/channels" class="nav-item" :class="{ active: isActive('/channels') || isActive('/channel/') }"
            aria-label="频道" title="频道" :aria-description="channelStore.totalBroadcastUnread ? channelStore.totalBroadcastUnread + ' 条广播未读' : undefined">
            <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.5"><path stroke-linecap="round" stroke-linejoin="round" d="m3 11 18-5v12L3 14v-3z"></path><path stroke-linecap="round" stroke-linejoin="round" d="M11.6 16.8a3 3 0 1 1-5.8-1.6"></path></svg>
            <span>频道</span>
            <el-badge v-if="channelUnreadBadge" :value="channelUnreadBadge" :max="UNREAD_DISPLAY_MAX" class="nav-badge" aria-hidden="true" />
          </router-link>
          <!-- 联系人 -->
          <router-link to="/contacts" class="nav-item" :class="{ active: isActive('/contacts') }">
            <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke="currentColor"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="1.5" d="M12 4.354a4 4 0 110 5.292M15 21H3v-1a6 6 0 0112 0v1zm0 0h6v-1a6 6 0 00-9-5.197M13 7a4 4 0 11-8 0 4 4 0 018 0z"></path></svg>
            <span>联系人</span>
          </router-link>
          <!-- 设置 -->
          <router-link :to="{ name: 'Settings' }" class="nav-item" :class="{ active: route.matched.some(record => record.name === 'Settings') }"
            aria-label="设置" title="设置">
            <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke="currentColor"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="1.5" d="M10.325 4.317c.426-1.756 2.924-1.756 3.35 0a1.724 1.724 0 002.573 1.066c1.543-.94 3.31.826 2.37 2.37a1.724 1.724 0 001.066 2.573c1.756.426 1.756 2.924 0 3.35a1.724 1.724 0 00-1.066 2.573c.94 1.543-.826 3.31-2.37 2.37a1.724 1.724 0 00-2.573 1.066c-.426 1.756-2.924 1.756-3.35 0a1.724 1.724 0 00-2.573-1.066c-1.543.94-3.31-.826-2.37-2.37a1.724 1.724 0 00-1.066-2.573c-1.756-.426-1.756-2.924 0-3.35a1.724 1.724 0 001.066-2.573c-.94-1.543.826-3.31 2.37-2.37.996.608 2.296.07 2.572-1.065z"></path><path stroke-linecap="round" stroke-linejoin="round" stroke-width="1.5" d="M15 12a3 3 0 11-6 0 3 3 0 016 0z"></path></svg>
            <span>设置</span>
          </router-link>
        </div>

        <div v-if="desktopAvailable" class="nav-section">
          <button class="nav-item desktop-nav" @click="panels = 'mentions'">提及我</button>
          <button class="nav-item desktop-nav" @click="panels = 'reminders'">消息提醒</button>
        </div>

        <div v-if="visibleAdminSections.length" class="nav-section">
          <div class="nav-divider"></div>
          <router-link
            v-for="section in visibleAdminSections"
            :key="section.tabs[0].name"
            :to="isAdmin ? `/admin/${section.tabs[0].name}` : { name: 'StickerModeration' }"
            class="nav-item"
            :class="{ active: adminSection === section }"
            :aria-current="adminSection === section ? 'location' : undefined"
            :aria-label="section.label"
            :title="section.label"
          >
            <component :is="section.icon" aria-hidden="true" />
            <span>{{ section.label }}</span>
          </router-link>
        </div>
      </nav>

      <!-- 成长入口 + 用户信息 -->
      <div class="sidebar-footer">
        <CreditsEntry @overview="creditsOverview = $event" />
        <button type="button" class="sidebar-user" title="个人资料" aria-label="个人资料" @click="$router.push('/settings')">
          <span class="user-avatar">
            <AvatarImage :src="userStore.currentUser?.avatar">{{ displayName[0] || '用' }}</AvatarImage>
          </span>
          <span class="sidebar-user-meta">
            <span class="sidebar-user-name">{{ displayName }}</span>
            <span class="sidebar-user-role">{{ roleLabel }}</span>
          </span>
          <span v-if="creditBalance" class="sidebar-user-credit" :title="`可用 AI 额度 ${creditBalance} 次`">{{ creditBalance }}</span>
        </button>
      </div>
    </div>

    <!-- 主内容区 -->
    <div class="main-wrapper">
      <router-view />
    </div>

    <DesktopSearch v-if="desktopAvailable" />
    <MessageSearch v-else />
    <DesktopInbox v-if="desktopAvailable" />

    <!-- 未读公告弹框 -->
    <el-dialog v-model="showAnnouncementDialog" title="新公告通知" width="min(500px, 92vw)" :close-on-click-modal="false">
      <div v-for="a in announcementStore.unreadList" :key="a.id" class="unread-announcement-item">
        <div class="unread-ann-title">
          <span v-if="a.type === 'IMPORTANT'" style="color:#EF4444">[重要]</span>
          {{ a.title }}
        </div>
        <div class="unread-ann-content">{{ a.content }}</div>
        <el-button size="small" type="primary" @click="handleAnnouncementRead(a.id)">我知道了</el-button>
      </div>
      <div v-if="announcementStore.unreadList.length > 1" style="text-align:center;margin-top:12px;">
        <el-button @click="handleAllAnnouncementRead">全部已读</el-button>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import AvatarImage from '@/components/AvatarImage.vue'
import CreditsEntry from '@/components/CreditsEntry.vue'
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { Bell, Search as SearchIcon } from '@element-plus/icons-vue'
import { adminSections, getAdminSection } from '@/router/adminSections'
import DesktopSearch from '@/components/DesktopSearch.vue'
import MessageSearch from '@/components/MessageSearch.vue'
import DesktopInbox from '@/components/DesktopInbox.vue'
import { desktopAvailable, openDesktopSearch, panels, reminderSource, searchScope } from '@/utils/desktop'
import request from '@/utils/request'
import { cancelUserPreferencesSync, readUserPreferences, syncUserPreferences } from '@/utils/userPreferences'
import { useRoute } from 'vue-router'
import { useStickerStore } from '@/stores/sticker'
import '@/styles/stickers.css'
import { useUserStore } from '@/stores/user'
import { useConversationStore } from '@/stores/conversation'
import { useMessageStore } from '@/stores/message'
import { useNotificationStore } from '@/stores/notification'
import { useAnnouncementStore } from '@/stores/announcement'
import { useChannelStore } from '@/stores/channel'
import wsClient from '@/utils/websocket'
import { BASE_TITLE, UNREAD_DISPLAY_MAX, formatUnreadTitle } from '@/utils/tabTitle'
import { onUnreadChanged } from '@/utils/crossTabUnread'
import type { CreditOverview } from '@/api/growth'

const route = useRoute()
const adminSection = computed(() => getAdminSection(route.meta.adminTab))
const userStore = useUserStore()
const conversationStore = useConversationStore()
const stickers = useStickerStore()
const refreshStickerAccess = () => { void stickers.check().catch(() => {}) }
const announcementStore = useAnnouncementStore()
const channelStore = useChannelStore()
// 全局导航角标仅统计广播未读；讨论未读只在频道页 Tab 与列表条目内展示（需求 AC-07 口径）
const channelUnreadBadge = computed(() =>
  Math.min(channelStore.totalBroadcastUnread, UNREAD_DISPLAY_MAX))
const notificationStore = useNotificationStore()
const unreadInboxCount = computed(() => announcementStore.unreadList.length + notificationStore.unreadCount)
const totalUnread = computed(() =>
  conversationStore.conversations.reduce((sum, conv) => sum + (conv.type === 'CHANNEL' ? 0 : conv.unreadCount || 0), 0)
    + channelStore.totalBroadcastUnread + unreadInboxCount.value
)
watch(totalUnread, count => { document.title = formatUnreadTitle(count) }, { immediate: true })
const refreshNotifications = () => { void notificationStore.fetchNotifications().catch(() => {}) }
// 标签页长时间在后台或断网期间收不到 WebSocket 推送，回到前台/恢复网络时全量补偿未读
const resyncUnread = () => {
  void conversationStore.fetchConversations(true).catch(() => {})
  void channelStore.fetchChannels().catch(() => {})
  refreshNotifications()
  void announcementStore.fetchUnread().catch(() => {})
}
// 通知偏好随账号保存在服务端，每次连接鉴权后同步到本地；频道页不经过消息页，不能只在消息页同步
const resyncAfterAuth = (data: { code?: number }) => {
  if (data?.code !== 200) return
  void syncUserPreferences().catch(() => {})
  resyncUnread()
}
function handleVisibilityChange() {
  if (document.visibilityState === 'visible') resyncUnread()
}
// 其他标签页发生已读动作时全量补偿本页未读
let unsubCrossTabUnread: (() => void) | undefined
const showAnnouncementDialog = ref(false)
function searchShortcut(event: KeyboardEvent) {
  if (!event.isComposing && (event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    openDesktopSearch()
  }
}
function handleReminder() {
  refreshNotifications()
  if (panels.value === 'reminders') return
  const prefs = readUserPreferences()
  if (prefs.message && prefs.desktop && 'Notification' in window && Notification.permission === 'granted') {
    const notice = new Notification('无界 IM · 消息提醒', { body: '有一条消息待处理', tag: 'wujie-message-reminder' })
    notice.onclick = () => { window.focus(); panels.value = 'reminders' }
  }
}
let disposed = false
onUnmounted(() => {
  disposed = true
  cancelUserPreferencesSync()
  window.removeEventListener('keydown', searchShortcut)
  wsClient.off('message_reminder', handleReminder)
  wsClient.off('notification', refreshNotifications)
  wsClient.off('auth', resyncAfterAuth)
  wsClient.close()
  window.removeEventListener('focus', refreshNotifications)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  window.removeEventListener('online', resyncUnread)
  unsubCrossTabUnread?.()
  announcementStore.clear()
  notificationStore.clear()
  panels.value = null
  searchScope.value = undefined
  reminderSource.value = undefined
  conversationStore.clearConversations()
  useMessageStore().clear()
  desktopAvailable.value = false
  window.removeEventListener('focus', refreshStickerAccess)
  stickers.clear()
  document.title = BASE_TITLE
})

// 页面加载时获取用户信息（处理刷新/直接访问的情况）
onMounted(async () => {
  window.addEventListener('keydown', searchShortcut)
  window.addEventListener('focus', refreshStickerAccess)
  refreshStickerAccess()
  channelStore.initWsListener()
  void channelStore.fetchChannels().catch(() => {})
  wsClient.on('message_reminder', handleReminder)
  wsClient.on('notification', refreshNotifications)
  wsClient.on('auth', resyncAfterAuth)
  window.addEventListener('focus', refreshNotifications)
  document.addEventListener('visibilitychange', handleVisibilityChange)
  window.addEventListener('online', resyncUnread)
  unsubCrossTabUnread = onUnreadChanged(resyncUnread)
  const account = localStorage.getItem('userId')
  void request.get('/desktop/available', { silent: true, accountId: account || undefined }).then(result => {
    if (account === localStorage.getItem('userId')) desktopAvailable.value = result.data === true
  }).catch(() => {})

  if (!userStore.currentUser) {
    await userStore.fetchCurrentUser()
  }
  if (disposed || account !== localStorage.getItem('userId')) return
  // 如果 isAdmin 未设置，从用户 role 判断
  if (localStorage.getItem('isAdmin') === null && userStore.currentUser) {
    const isAdmin = (userStore.currentUser.role === 'ADMIN')
    localStorage.setItem('isAdmin', isAdmin ? 'true' : 'false')
  }
  // 建立 WebSocket 连接
  const token = localStorage.getItem('accessToken')
  if (token) {
    wsClient.connect(token)
  }
  if (route.name !== 'Announcement' || route.query.tab !== 'notifications') refreshNotifications()
  await announcementStore.fetchUnread().catch(() => {})
  if (announcementStore.unreadList.length > 0) showAnnouncementDialog.value = true
})

async function handleAnnouncementRead(id: number) {
  await announcementStore.markRead(id)
  if (announcementStore.unreadList.length === 0) {
    showAnnouncementDialog.value = false
  }
}

async function handleAllAnnouncementRead() {
  for (const a of [...announcementStore.unreadList]) {
    await announcementStore.markRead(a.id)
  }
  showAnnouncementDialog.value = false
}

const isAdmin = computed(() => {
  return localStorage.getItem('isAdmin') === 'true'
})

// 侧边栏用户区：名称 + AI 额度余额（成长体系关闭时只显示名称）
const creditsOverview = ref<CreditOverview>()
const displayName = computed(() =>
  userStore.currentUser?.nickname || userStore.currentUser?.username || '未登录')
const roleLabel = computed(() => userStore.currentUser?.role === 'ADMIN' ? '管理员' : '普通用户')
const creditBalance = computed(() => creditsOverview.value?.balance ?? '')

const visibleAdminSections = computed(() => {
  if (isAdmin.value) return adminSections
  const contentSection = getAdminSection('stickers')
  return stickers.canManageStickers && contentSection ? [contentSection] : []
})

function isActive(path: string) {
  return route.path === path
}
</script>

<style scoped>
.desktop-nav { width:100%; border:0; background:transparent; font:inherit; cursor:pointer; text-align:left }
.layout {
  display: flex;
  height: 100vh;
  overflow: hidden;
  font-family: 'Inter', 'PingFang SC', 'Microsoft YaHei', sans-serif;
}

.sidebar {
  width: 220px;
  background: var(--bg-primary);
  border-right: 1px solid var(--border);
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
}

.sidebar-logo {
  height: 56px;
  padding: 0 16px;
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 700;
  font-size: 18px;
  color: var(--primary);
  border-bottom: 1px solid var(--border);
}
.sidebar-logo svg {
  width: 28px;
  height: 28px;
}

.sidebar-nav {
  flex: 1;
  padding: 8px;
  overflow-y: auto;
}

.nav-section {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.nav-divider {
  height: 1px;
  background: var(--border);
  margin: 8px 4px;
}

.nav-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: 8px;
  cursor: pointer;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 500;
  transition: all 0.15s;
  text-decoration: none;
}
.nav-item:hover {
  background: var(--bg-tertiary);
  color: var(--text-primary);
}
.nav-item.active {
  background: var(--primary-light);
  color: var(--primary);
}
.nav-item svg {
  width: 18px;
  height: 18px;
  flex-shrink: 0;
}
.nav-badge :deep(.el-badge__content) {
  font-size: 10px;
}

.sidebar-footer {
  padding: 12px 16px;
  border-top: 1px solid var(--border);
}

.sidebar-user {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 8px 7px;
  margin: 6px 0 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  font: inherit;
  text-align: left;
  cursor: pointer;
  transition: background 0.15s;
}
.sidebar-user:hover {
  background: var(--bg-tertiary);
}
.sidebar-user:focus-visible {
  outline: 2px solid var(--primary);
  outline-offset: 1px;
}

.sidebar-user-meta {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.35;
}
.sidebar-user-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.sidebar-user-role {
  font-size: 11px;
  color: var(--text-muted);
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.sidebar-user-credit {
  margin-left: auto;
  flex-shrink: 0;
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--primary-light);
  color: var(--primary);
  font-size: 11px;
  font-weight: 600;
  line-height: 17px;
}

.user-avatar {
  flex-shrink: 0;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: var(--primary);
  display: flex;
  align-items: center;
  justify-content: center;
  color: white;
  font-weight: 600;
  font-size: 13px;
  cursor: pointer;
  transition: opacity 0.15s;
}
.sidebar-user:hover .user-avatar {
  opacity: 0.85;
}

.main-wrapper {
  flex: 1;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background: var(--bg-secondary);
}

.unread-announcement-item {
  padding: 12px;
  border-bottom: 1px solid var(--border);
}
.unread-ann-title {
  font-weight: 600;
  font-size: 15px;
  margin-bottom: 6px;
}
.unread-ann-content {
  font-size: 13px;
  color: var(--text-secondary);
  margin-bottom: 8px;
  line-height: 1.6;
}

@media (max-width: 850px) {
  .sidebar { width: 62px; }
  .sidebar-logo span, .nav-item span { display: none; }
  .sidebar-logo { padding: 0 16px; }
  .nav-item { justify-content: center; padding: 10px 6px; position: relative; }
  .nav-item .nav-badge { position: absolute; top: 1px; right: 1px; }
  .nav-badge :deep(.el-badge__content) { display: inline-flex; }
  .sidebar-user { justify-content: center; padding: 6px 0; margin: 6px 0 0; }
  .sidebar-user-meta, .sidebar-user-credit { display: none; }
}
</style>

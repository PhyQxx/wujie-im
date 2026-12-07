<template>
  <main class="inbox-page" aria-labelledby="inbox-heading">
    <h2 id="inbox-heading">公告消息</h2>
    <el-tabs :model-value="activeTab" class="inbox-tabs" @update:model-value="selectTab">
      <el-tab-pane v-for="tab in tabs" :key="tab.key" :name="tab.key">
        <template #label>
          {{ tab.label }}
          <span v-if="tab.unread" class="tab-count" :aria-label="tab.unread + ' 条未读'">{{ tab.unread > 99 ? '99+' : tab.unread }}</span>
        </template>

        <div v-if="activeTab === tab.key" class="inbox-panel">
          <div v-if="tab.key === 'notifications' && tab.unread" class="inbox-actions">
            <el-button size="small" :loading="markingAll" @click="markAllNotificationsRead">全部已读</el-button>
          </div>
          <p v-if="error" class="inbox-empty" role="alert">
            {{ tab.label }}加载失败 <el-button link type="primary" @click="loadTab(tab.key)">重试</el-button>
          </p>
          <p v-else-if="loading && !entries.length" class="inbox-empty" role="status">正在加载…</p>
          <p v-else-if="!entries.length" class="inbox-empty">{{ tab.empty }}</p>
          <ul v-else class="inbox-list">
            <li v-for="entry in entries" :key="entry.kind + ':' + entry.item.id">
              <button type="button" class="inbox-entry" :class="{ unread: !entry.item.isRead }" @click="openEntry(entry)">
                <span class="entry-icon" aria-hidden="true">
          <AppIcon :name="entry.icon" :size="18" />
        </span>
                <span class="entry-body">
                  <strong>{{ entry.item.title }}</strong>
                  <span class="entry-summary">{{ entry.item.content }}</span>
                  <time :datetime="entry.time">{{ formatTime(entry.time) }}</time>
                </span>
                <span v-if="!entry.item.isRead" class="unread-dot" aria-label="未读"></span>
              </button>
            </li>
          </ul>
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="showAnnouncement" :title="currentAnnouncement?.title" width="min(520px, 94vw)">
      <div class="announcement-detail" v-html="safeHtml(currentAnnouncement?.content)"></div>
      <template #footer>
        <el-button type="primary" :loading="markingAnnouncement" @click="confirmAnnouncement">我知道了</el-button>
      </template>
    </el-dialog>
    <el-dialog :model-value="Boolean(channelNotice)" :title="channelNotice?.title" width="min(520px, 94vw)"
      @update:model-value="(open: boolean) => { if (!open) channelNotice = undefined }">
      <time v-if="channelNotice" :datetime="channelNotice.createTime">{{ formatTime(channelNotice.createTime) }}</time>
      <p class="channel-notice-content">{{ channelNotice?.content }}</p>
      <template v-if="channelNotice?.type === 'CHANNEL_JOIN_AGREED' && channelNotice.sourceId" #footer>
        <el-button type="primary" @click="openApprovedChannel">打开频道</el-button>
      </template>
    </el-dialog>
  </main>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { Announcement, Notification } from '@/types'
import { useAnnouncementStore } from '@/stores/announcement'
import { useNotificationStore } from '@/stores/notification'
import { navigateMessage } from '@/utils/desktop'
import request from '@/utils/request'
import { safeHtml } from '@/utils/safeHtml'
import AppIcon from '@/components/AppIcon.vue'
import type { IconName } from '@/components/appIcons'

type Tab = 'announcements' | 'notifications'
type Entry = { kind: 'announcement'; item: Announcement; time: string; icon: IconName }
  | { kind: 'notification'; item: Notification; time: string; icon: IconName }

const route = useRoute()
const router = useRouter()
const announcements = useAnnouncementStore()
const notifications = useNotificationStore()
const channelNotice = ref<Notification>()
const activeTab = computed<Tab>(() => route.query.tab === 'notifications' ? 'notifications' : 'announcements')
const tabs = computed<{ key: Tab; label: string; empty: string; unread: number }[]>(() => [
  { key: 'announcements', label: '平台公告', empty: '暂无公告', unread: announcements.unreadList.length },
  { key: 'notifications', label: '消息通知', empty: '暂无通知', unread: notifications.unreadCount }
])
const notificationIcons: Record<string, IconName> = { FRIEND_REQUEST: 'user-plus', GROUP_JOIN: 'users-group', MESSAGE: 'chat', MESSAGE_REMINDER: 'chat', STICKER: 'sticker-studio', CHANNEL_MODERATION: 'notice', CHANNEL_JOIN_AGREED: 'users-group', CHANNEL_JOIN_REJECTED: 'notice', CHANNEL_PLAN_FAILED: 'notice' }
const entries = computed<Entry[]>(() => activeTab.value === 'announcements'
  ? announcements.announcements.map(item => ({
    kind: 'announcement', item, icon: item.type === 'IMPORTANT' ? 'megaphone' : 'notice', time: item.publishTime || item.createTime
  }))
  : notifications.notifications.map(item => ({
    kind: 'notification', item, icon: notificationIcons[item.type] || 'notification', time: item.createTime
  })))
const loading = computed(() => activeTab.value === 'announcements' ? announcements.loading : notifications.loading)
const error = ref(false)
const currentAnnouncement = ref<Announcement>()
const showAnnouncement = ref(false)
const markingAnnouncement = ref(false)
const markingAll = ref(false)

function selectTab(tab: string | number) {
  if (tab === activeTab.value) return
  void router.push({ query: { ...route.query, tab: tab === 'notifications' ? 'notifications' : undefined }, hash: route.hash })
}

async function loadTab(tab: Tab) {
  error.value = false
  try {
    if (tab === 'announcements') await announcements.fetchPublished()
    else await notifications.fetchNotifications()
  } catch {
    if (tab === activeTab.value) error.value = true
  }
}

watch(activeTab, tab => { void loadTab(tab) }, { immediate: true })

function formatTime(time: string) {
  if (!time) return ''
  const date = new Date(time)
  const elapsed = Date.now() - date.getTime()
  if (elapsed < 60000) return '刚刚'
  if (elapsed < 3600000) return Math.floor(elapsed / 60000) + '分钟前'
  if (elapsed < 86400000) return Math.floor(elapsed / 3600000) + '小时前'
  return date.toLocaleDateString()
}

async function openEntry(entry: Entry) {
  if (entry.kind === 'announcement') {
    currentAnnouncement.value = entry.item
    showAnnouncement.value = true
    return
  }
  const item = entry.item
  if (['CHANNEL_MODERATION', 'CHANNEL_JOIN_AGREED', 'CHANNEL_JOIN_REJECTED', 'CHANNEL_PLAN_FAILED'].includes(item.type)) channelNotice.value = item
  try {
    if (!item.isRead) await notifications.markRead(item.id)
    if (item.type === 'MESSAGE_REMINDER' && item.sourceId) {
      const response = await request.get('/desktop/reminders/' + item.sourceId)
      await navigateMessage(router, response.data.conversationId, response.data.messageId)
    } else if (item.type === 'STICKER' && item.sourceId) {
      await router.push({ name: 'StickerStudio', params: { id: item.sourceId } })
    } else if (item.type === 'FRIEND_REQUEST' || item.type === 'GROUP_JOIN') {
      await router.push('/contacts')
    }
  } catch { /* 请求层显示错误，可再次打开通知。 */ }
}

async function openApprovedChannel() {
  const id = channelNotice.value?.sourceId
  if (!id) return
  channelNotice.value = undefined
  await router.push({ name: 'Channels', query: { channel: String(id) } })
}

async function confirmAnnouncement() {
  if (markingAnnouncement.value) return
  markingAnnouncement.value = true
  try {
    if (currentAnnouncement.value && !currentAnnouncement.value.isRead) {
      await announcements.markRead(currentAnnouncement.value.id)
    }
    showAnnouncement.value = false
  } catch { /* 保留公告详情以便重试。 */ }
  finally { markingAnnouncement.value = false }
}

async function markAllNotificationsRead() {
  if (markingAll.value) return
  markingAll.value = true
  try { await notifications.markAllRead() }
  catch { /* 请求层显示错误，可再次尝试。 */ }
  finally { markingAll.value = false }
}
</script>

<style scoped>
.channel-notice-content { white-space: pre-wrap; overflow-wrap: anywhere; }
.inbox-page {
  flex: 1;
  min-height: 0;
  padding: clamp(12px, 3vw, 24px);
  overflow: auto;
}
h2 { margin: 0 0 10px; font-size: 20px; }
.inbox-tabs { max-width: 920px; }
.inbox-tabs :deep(.el-tabs__item.is-active) { color: var(--primary); }
.inbox-tabs :deep(.el-tabs__active-bar) { background: var(--primary); }
.inbox-tabs :deep(.el-tabs__item:focus-visible) { outline: 2px solid var(--primary); outline-offset: -3px; }
.tab-count {
  display: inline-block;
  color: var(--primary);
  background: var(--primary-light);
  border-radius: 9px;
  padding: 0 6px;
  margin-left: 5px;
  font-size: 11px;
  line-height: 18px;
}
.inbox-actions { display: flex; justify-content: flex-end; margin-bottom: 8px; }
.inbox-list { display: grid; gap: 8px; margin: 0; padding: 0; list-style: none; }
.inbox-entry {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  width: 100%;
  padding: 13px;
  border: 1px solid transparent;
  border-radius: 11px;
  background: var(--surface-2);
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
}
.inbox-entry:hover { border-color: var(--border); background: var(--surface-3); }
.inbox-entry.unread { background: var(--primary-light); }
.inbox-entry:focus-visible { outline: 2px solid var(--primary); outline-offset: -2px; }
.entry-icon {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  flex-shrink: 0;
  border-radius: 9px;
  background: var(--bg-primary);
  font-size: 17px;
}
.entry-body { display: grid; flex: 1; min-width: 0; gap: 4px; }
.entry-body strong { font-size: 14px; overflow-wrap: anywhere; }
.entry-summary { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.entry-summary, .inbox-empty { color: var(--text-secondary); font-size: 13px; }
time { color: var(--text-secondary); font-size: 12px; }
.unread-dot { width: 8px; height: 8px; border-radius: 50%; background: var(--primary); flex-shrink: 0; margin-top: 5px; }
.inbox-empty { text-align: center; padding: 24px 8px; }
.announcement-detail { line-height: 1.8; white-space: pre-wrap; overflow-wrap: anywhere; }
</style>

<template>
  <div v-if="channel" class="channel-view">
    <div class="channel-header">
      <div class="channel-header-avatar" :style="{ background: avatarBg }"><AvatarImage :src="channel.avatar">{{ initial }}</AvatarImage></div>
      <div class="channel-header-info">
        <div class="channel-header-name">
          {{ channel.name }}
          <el-tag v-if="channel.type === 'PRIVATE'" size="small" type="info">私密</el-tag>
        </div>
        <div class="channel-header-sub">{{ channel.memberCount }} 名成员{{ roleSuffix }}</div>
      </div>
      <div class="channel-header-actions">
        <el-dropdown trigger="click" @command="changePreference">
          <button type="button" class="header-btn" aria-label="频道操作" title="频道操作">
            <el-icon :size="20"><MoreFilled /></el-icon>
          </button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="pinned">{{ channel.pinned ? '取消置顶频道' : '置顶频道' }}</el-dropdown-item>
              <el-dropdown-item command="muted">{{ channel.muted ? '取消静音' : '静音频道' }}</el-dropdown-item>
              <el-dropdown-item v-if="canManage" command="plans" divided>广播计划</el-dropdown-item>
              <el-dropdown-item v-if="canManage" command="metrics">频道运营数据</el-dropdown-item>
              <el-dropdown-item command="summary">讨论小结</el-dropdown-item>
              <el-dropdown-item command="report" divided>举报频道</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <button type="button" class="header-btn" title="搜索频道消息" aria-label="搜索频道消息" @click="searchOpen = true">
          <el-icon :size="20"><Search /></el-icon>
        </button>
        <button class="header-btn" title="频道成员" aria-label="频道成员" @click="$emit('manage-members')">
          <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke="currentColor"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="1.5" d="M12 4.354a4 4 0 110 5.292M15 21H3v-1a6 6 0 0112 0v1zm0 0h6v-1a6 6 0 00-9-5.197M13 7a4 4 0 11-8 0 4 4 0 018 0z"></path></svg>
        </button>
        <button v-if="canManage" class="header-btn" title="频道设置" aria-label="频道设置" @click="$emit('manage-settings')">
          <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke="currentColor"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="1.5" d="M10.325 4.317c.426-1.756 2.924-1.756 3.35 0a1.724 1.724 0 002.573 1.066c1.543-.94 3.31.826 2.37 2.37a1.724 1.724 0 001.066 2.573c1.756.426 1.756 2.924 0 3.35a1.724 1.724 0 00-1.066 2.573c.94 1.543-.826 3.31-2.37 2.37a1.724 1.724 0 00-2.573 1.066c-.426 1.756-2.924 1.756-3.35 0a1.724 1.724 0 00-2.573-1.066c-1.543.94-3.31-.826-2.37-2.37a1.724 1.724 0 00-1.066-2.573c-1.756-.426-1.756-2.924 0-3.35a1.724 1.724 0 001.066-2.573c-.94-1.543.826-3.31 2.37-2.37.996.608 2.296.07 2.572-1.065z"></path><path stroke-linecap="round" stroke-linejoin="round" stroke-width="1.5" d="M15 12a3 3 0 11-6 0 3 3 0 016 0z"></path></svg>
        </button>
      </div>
    </div>
    <div v-if="channel.status === 'SUSPENDED'" class="channel-paused" role="status">频道已暂停，仍可查看历史消息。</div>
    <div v-if="channel.announcement" class="announcement-bar">
      <span class="announcement-label">公告</span>
      <span class="announcement-text">{{ channel.announcement }}</span>
    </div>
    <div v-if="channel.pinnedMessageId" class="announcement-bar">
      <el-button link type="primary" @click="locate(String(channel.pinnedMessageId))">查看置顶广播</el-button>
      <el-button v-if="canManage" link @click="removePin">取消置顶广播</el-button>
    </div>
    <ChannelSearch v-model="searchOpen" :channel-id="channel.id" @locate="locate" />
    <ChannelReportDialog v-model="reportOpen" :channel-id="channel.id" :message-id="reportMessageId" />
    <ChannelBroadcastPlans v-if="canManage" v-model="plansOpen" :channel-id="channel.id" :owner="channel.role === 'OWNER'"
      :paused="channel.status === 'SUSPENDED'" @locate="locate" />
    <ChannelInsights v-model="insightsOpen" :mode="insightsMode" :channel-id="channel.id" @locate="locate" />
    <div class="channel-body">
      <div class="ticker-slot"><BroadcastTicker /></div>
      <ChannelHistory v-if="channelStore.historyMessageId" :key="channelStore.historyMessageId"
        :channel="channel" :message-id="channelStore.historyMessageId" @latest="backToLatest"
        @report="beginReport" @topic="openTopic" @source="locate" />
      <DiscussionStream v-show="!channelStore.historyMessageId" @report="beginReport"
        @source="locate" @all="backToLatest" />
    </div>
    <el-drawer v-model="broadcastDrawer" title="频道广播" size="420px" class="broadcast-drawer">
      <BroadcastStream @report="beginReport" @topic="openTopic" />
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import AvatarImage from '@/components/AvatarImage.vue'
import { computed, ref, watch, watchEffect } from 'vue'
import { MoreFilled, Search } from '@element-plus/icons-vue'
import { useRouter } from 'vue-router'
import request from '@/utils/request'
import { useChannelStore } from '@/stores/channel'
import type { Message } from '@/types'
import BroadcastStream from './BroadcastStream.vue'
import BroadcastTicker from './BroadcastTicker.vue'
import DiscussionStream from './DiscussionStream.vue'
import ChannelSearch from './ChannelSearch.vue'
import ChannelHistory from './ChannelHistory.vue'
import ChannelReportDialog from './ChannelReportDialog.vue'
import ChannelBroadcastPlans from './ChannelBroadcastPlans.vue'
import ChannelInsights from './ChannelInsights.vue'

defineEmits<{ 'manage-members': []; 'manage-settings': [] }>()

const channelStore = useChannelStore()
const router = useRouter()
const searchOpen = ref(false)
const reportOpen = ref(false)
const reportMessageId = ref<number>()
const plansOpen = ref(false)
const insightsOpen = ref(false)
const insightsMode = ref<'metrics' | 'summary'>('summary')
const channel = computed(() => channelStore.currentChannel)
const canManage = computed(() => channel.value?.role === 'OWNER' || channel.value?.role === 'ADMIN')
const roleSuffix = computed(() => {
  if (channel.value?.role === 'OWNER') return ' · 你是频道主'
  if (channel.value?.role === 'ADMIN') return ' · 你是管理员'
  return ''
})
const initial = computed(() => channel.value?.name?.[0] || '频')
const avatarBg = computed(() =>
  channel.value?.type === 'PRIVATE'
    ? 'linear-gradient(135deg, #64748B, #475569)'
    : 'linear-gradient(135deg, var(--primary), #7C3AED)')
const broadcastDrawer = computed({
  get: () => channelStore.broadcastDrawerOpen,
  set: (open: boolean) => open ? channelStore.openBroadcastDrawer() : channelStore.closeBroadcastDrawer()
})

async function backToLatest() {
  const current = channel.value
  if (!current) return
  if (channelStore.historyMessageId || channelStore.topicMessageId) {
    await router.replace({ name: 'Channels', query: { channel: String(current.id) } })
  }
  channelStore.clearDiscussionUnread(current.id)
}

function locate(messageId: string | number) {
  if (!channel.value) return
  searchOpen.value = false
  void router.push({ name: 'Channels', query: { channel: String(channel.value.id), message: String(messageId) } })
}

function openTopic(messageId: number) {
  if (!channel.value) return
  void router.push({ name: 'Channels', query: { channel: String(channel.value.id), topic: String(messageId) } })
}

function beginReport(messageId?: number) {
  reportMessageId.value = messageId
  reportOpen.value = true
}

// 进入频道即广播已读：悬浮条已开始轮播全部内容；历史广播仅拉最近 30 条供悬浮条与抽屉共用
const BROADCAST_ENTRY_PAGE_SIZE = 30
let pendingBroadcastRead = 0
async function loadBroadcastHistory(channelId: number) {
  const ch = channelStore.channels.find(c => c.id === channelId)
  if (!ch?.conversationId) return
  try {
    const res = await request.get(`/conversation/${ch.conversationId}/messages`, {
      params: { limit: BROADCAST_ENTRY_PAGE_SIZE, stream: 'BROADCAST' }
    })
    if (channelStore.currentChannelId !== channelId) return
    const bucket = channelStore.broadcastMessages[channelId] || (channelStore.broadcastMessages[channelId] = [])
    for (const m of (res.data || []) as Message[]) {
      if (!bucket.some(row => Number(row.id) === Number(m.id))) bucket.push(m)
    }
    bucket.sort((a, b) => Number(a.id) - Number(b.id))
    await markBroadcastReadOnEntry(channelId)
  } catch { /* 请求层提示 */ }
}

async function markBroadcastReadOnEntry(channelId: number) {
  const ch = channelStore.channels.find(c => c.id === channelId)
  const bucket = channelStore.broadcastMessages[channelId] || []
  const messageId = Number(bucket[bucket.length - 1]?.id) || 0
  if (!ch?.conversationId || !messageId || pendingBroadcastRead === messageId) return
  pendingBroadcastRead = messageId
  try {
    await request.put('/message/read', { conversationId: ch.conversationId, messageId, stream: 'BROADCAST' })
    if (channelStore.currentChannelId === channelId) channelStore.clearUnread(channelId)
  } catch { /* 保留未读状态，下次进入重新同步 */ }
  finally { if (pendingBroadcastRead === messageId) pendingBroadcastRead = 0 }
}

async function changePreference(field: 'pinned' | 'muted' | 'report' | 'plans' | 'metrics' | 'summary') {
  if (field === 'report') {
    beginReport()
    return
  }
  if (field === 'plans') {
    plansOpen.value = true
    return
  }
  if (field === 'metrics' || field === 'summary') {
    insightsMode.value = field
    insightsOpen.value = true
    return
  }
  const current = channel.value
  if (!current) return
  await channelStore.updatePreferences(current.id, { [field]: !current[field] }).catch(() => {})
}

async function removePin() {
  if (channel.value) await channelStore.pinBroadcast(channel.value.id, null).catch(() => {})
}

watch(() => channelStore.currentChannelId, id => {
  if (!id) return
  void channelStore.fetchMembers(id).catch(() => {})
  void loadBroadcastHistory(id)
  channelStore.clearDiscussionUnread(id)
}, { immediate: true })

watch([() => channelStore.historyMessageId, () => channelStore.topicMessageId], ([history, topic]) => {
  if (!history && !topic && channelStore.currentChannelId) {
    void markBroadcastReadOnEntry(channelStore.currentChannelId)
  }
})

// 历史接口不返回发送者昵称，用成员表就地补齐（保持对象引用，WS 原位更新不受影响）
watchEffect(() => {
  const ch = channel.value
  if (!ch || !channelStore.members.length) return
  for (const bucket of [channelStore.broadcastMessages[ch.id], channelStore.discussionMessages[ch.id]]) {
    for (const m of bucket || []) fillSenderName(m)
  }
})

function fillSenderName(m: Message) {
  if (m.senderName || String(m.contentType || '').toUpperCase() === 'SYSTEM') return
  const member = channelStore.members.find(row => row.userId === m.senderId)
  if (member) m.senderName = member.nickname || member.username || '用户'
}
</script>

<style scoped>
.channel-paused { margin: 10px 16px 0; padding: 8px 12px; border-radius: 8px; color: var(--el-color-warning-dark-2); background: var(--el-color-warning-light-9); }
.channel-view { display: flex; flex-direction: column; height: 100%; overflow: hidden; background: var(--surface-1); }
.channel-header {
  height: 56px; padding: 0 16px; border-bottom: 1px solid var(--border);
  display: flex; align-items: center; gap: 12px; flex-shrink: 0;
}
.channel-header-avatar {
  width: 36px; height: 36px; border-radius: 10px; flex-shrink: 0;
  display: flex; align-items: center; justify-content: center;
  color: white; font-size: 14px; font-weight: 600;
}
.channel-header-info { flex: 1; min-width: 0; }
.channel-header-name { font-size: 14px; font-weight: 600; display: flex; align-items: center; gap: 6px; }
.channel-header-sub { font-size: 11px; color: var(--text-secondary); margin-top: 1px; }
.channel-header-actions { display: flex; gap: 4px; }
.header-btn {
  width: 34px; height: 34px; border: none; background: transparent; border-radius: 8px;
  cursor: pointer; display: flex; align-items: center; justify-content: center;
  color: var(--text-secondary); transition: all 0.15s;
}
.header-btn:hover { background: var(--surface-3); color: var(--text-primary); }
.header-btn svg { width: 18px; height: 18px; }
.announcement-bar {
  display: flex; align-items: center; gap: 8px; margin: 10px 16px 0; padding: 8px 12px;
  background: #FFFBEB; border: 1px solid #FDE68A; border-radius: 10px; flex-shrink: 0;
}
.announcement-label {
  flex-shrink: 0; font-size: 11px; font-weight: 600; color: #B45309;
  background: #FEF3C7; border-radius: 6px; padding: 1px 8px;
}
.announcement-text {
  flex: 1; font-size: 12px; color: #92400E; line-height: 1.5;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.channel-body { position: relative; flex: 1; min-height: 0; display: flex; flex-direction: column; overflow: hidden; }
.ticker-slot {
  position: absolute; top: 12px; left: 0; right: 0; display: flex; justify-content: center;
  z-index: 5; pointer-events: none;
}
.ticker-slot :deep(.broadcast-ticker) { pointer-events: auto; }
</style>

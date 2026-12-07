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
    <div class="channel-tabs" role="tablist">
      <button class="channel-tab" :class="{ active: channelStore.activeTab === 'broadcast' }" role="tab"
        :aria-selected="channelStore.activeTab === 'broadcast'" @click="switchTab('broadcast')">广播</button>
      <button class="channel-tab" :class="{ active: channelStore.activeTab === 'discussion' }" role="tab"
        :aria-selected="channelStore.activeTab === 'discussion'" @click="switchTab('discussion')">
        讨论
        <span v-if="channel.discussionUnread" class="tab-badge">{{ channel.discussionUnread > UNREAD_DISPLAY_MAX ? '99+' : channel.discussionUnread }}</span>
      </button>
    </div>
    <ChannelSearch v-model="searchOpen" :channel-id="channel.id" @locate="locate" />
    <ChannelReportDialog v-model="reportOpen" :channel-id="channel.id" :message-id="reportMessageId" />
    <ChannelBroadcastPlans v-if="canManage" v-model="plansOpen" :channel-id="channel.id" :owner="channel.role === 'OWNER'"
      :paused="channel.status === 'SUSPENDED'" @locate="locate" />
    <ChannelInsights v-model="insightsOpen" :mode="insightsMode" :channel-id="channel.id" @locate="locate" />
    <ChannelHistory v-if="channelStore.historyMessageId" :key="channelStore.historyMessageId"
      :channel="channel" :message-id="channelStore.historyMessageId" @latest="switchTab(channelStore.activeTab)"
      @report="beginReport" @topic="openTopic" @source="locate" />
    <BroadcastStream v-show="!channelStore.historyMessageId && !channelStore.topicMessageId && channelStore.activeTab === 'broadcast'"
      @report="beginReport" @topic="openTopic" />
    <DiscussionStream v-show="!channelStore.historyMessageId && channelStore.activeTab === 'discussion'" @report="beginReport"
      @source="locate" @all="switchTab('discussion')" />
  </div>
</template>

<script setup lang="ts">
import AvatarImage from '@/components/AvatarImage.vue'
import { computed, ref, watch, watchEffect } from 'vue'
import { MoreFilled, Search } from '@element-plus/icons-vue'
import { useRouter } from 'vue-router'
import { UNREAD_DISPLAY_MAX } from '@/utils/tabTitle'
import { useChannelStore, type ChannelTab } from '@/stores/channel'
import type { Message } from '@/types'
import BroadcastStream from './BroadcastStream.vue'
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
    : 'linear-gradient(135deg, #4F46E5, #7C3AED)')

async function switchTab(tab: ChannelTab) {
  channelStore.activeTab = tab
  if ((channelStore.historyMessageId || channelStore.topicMessageId) && channel.value) {
    await router.replace({ name: 'Channels', query: { channel: String(channel.value.id) } })
  }
  if (tab === 'discussion' && channel.value) channelStore.clearDiscussionUnread(channel.value.id)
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

watch(() => channelStore.topicMessageId, id => {
  if (id) channelStore.activeTab = 'discussion'
}, { immediate: true })

function beginReport(messageId?: number) {
  reportMessageId.value = messageId
  reportOpen.value = true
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
  if (id) void channelStore.fetchMembers(id).catch(() => {})
}, { immediate: true })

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
.channel-view { display: flex; flex-direction: column; height: 100%; overflow: hidden; background: var(--surface-1, #fff); }
.channel-header {
  height: 56px; padding: 0 16px; border-bottom: 1px solid var(--border, #E5E7EB);
  display: flex; align-items: center; gap: 12px; flex-shrink: 0;
}
.channel-header-avatar {
  width: 36px; height: 36px; border-radius: 10px; flex-shrink: 0;
  display: flex; align-items: center; justify-content: center;
  color: white; font-size: 14px; font-weight: 600;
}
.channel-header-info { flex: 1; min-width: 0; }
.channel-header-name { font-size: 14px; font-weight: 600; display: flex; align-items: center; gap: 6px; }
.channel-header-sub { font-size: 11px; color: var(--text-secondary, #6B7280); margin-top: 1px; }
.channel-header-actions { display: flex; gap: 4px; }
.header-btn {
  width: 34px; height: 34px; border: none; background: transparent; border-radius: 8px;
  cursor: pointer; display: flex; align-items: center; justify-content: center;
  color: var(--text-secondary, #6B7280); transition: all 0.15s;
}
.header-btn:hover { background: var(--surface-3, #F3F4F6); color: var(--text-primary, #111827); }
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
.channel-tabs { display: flex; gap: 4px; padding: 10px 16px 8px; flex-shrink: 0; }
.channel-tab {
  padding: 6px 18px; border: none; background: var(--surface-3, #F3F4F6); border-radius: 16px;
  font-size: 13px; font-weight: 500; font-family: inherit; cursor: pointer;
  color: var(--text-secondary, #6B7280); transition: all 0.15s;
  display: flex; align-items: center; gap: 5px;
}
.channel-tab.active { background: var(--primary, #4F46E5); color: white; }
.tab-badge {
  background: var(--danger, #EF4444); color: white; font-size: 10px; font-weight: 600;
  padding: 0 6px; border-radius: 10px; line-height: 16px;
}
</style>

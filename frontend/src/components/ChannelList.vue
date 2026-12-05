<template>
  <div class="channel-list">
    <div class="channel-list-header">
      <h2>频道</h2>
      <button class="add-btn" title="新建频道" aria-label="新建频道" @click="$emit('create')">
        <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke="currentColor">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 4v16m8-8H4"></path>
        </svg>
      </button>
    </div>
    <button type="button" class="square-entry" @click="$router.push('/channel/square')">
      <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke="currentColor">
        <path stroke-linecap="round" stroke-linejoin="round" stroke-width="1.5" d="M21 21l-4.35-4.35M11 19a8 8 0 100-16 8 8 0 000 16z"></path>
      </svg>
      <span>发现频道</span>
    </button>
    <button type="button" class="square-entry" @click="reportsOpen = true">
      <el-icon><Warning /></el-icon><span>我的举报</span>
    </button>
    <ChannelReports v-model="reportsOpen" />
    <div class="channel-items">
      <button v-for="ch in orderedChannels" :key="ch.id" type="button" class="channel-item"
        :class="{ active: ch.id === channelStore.currentChannelId }" @click="$emit('select', ch)">
        <div class="channel-avatar" :style="{ background: avatarBg(ch) }"><AvatarImage :src="ch.avatar">{{ (ch.name || '频')[0] }}</AvatarImage></div>
        <div class="channel-info">
          <div class="channel-name">
            <span class="channel-name-text">{{ ch.name }}</span>
            <el-icon v-if="ch.pinned" aria-label="已置顶" title="已置顶"><Top /></el-icon>
            <el-icon v-if="ch.muted" aria-label="已静音" title="已静音"><MuteNotification /></el-icon>
            <el-tag v-if="ch.type === 'PRIVATE'" size="small" type="info" class="channel-tag">私密</el-tag>
          </div>
          <div class="channel-sub">{{ ch.memberCount }} 名成员</div>
        </div>
        <span v-if="channelUnread(ch)" class="badge">{{ channelUnread(ch) > UNREAD_DISPLAY_MAX ? '99+' : channelUnread(ch) }}</span>
      </button>
      <div v-if="!channelStore.channels.length && !channelStore.loading" class="empty">
        还没有频道<br />去「发现频道」看看，或点右上角新建
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import AvatarImage from '@/components/AvatarImage.vue'
import { computed, ref } from 'vue'
import { MuteNotification, Top, Warning } from '@element-plus/icons-vue'
import ChannelReports from './ChannelReports.vue'
import { UNREAD_DISPLAY_MAX } from '@/utils/tabTitle'
import { useChannelStore } from '@/stores/channel'
import type { ChannelSummary } from '@/types'

defineEmits<{ create: []; select: [channel: ChannelSummary] }>()

const channelStore = useChannelStore()
const reportsOpen = ref(false)
const orderedChannels = computed(() => [...channelStore.channels].sort((a, b) => Number(!!b.pinned) - Number(!!a.pinned)))

function channelUnread(ch: ChannelSummary) {
  return (ch.unreadCount || 0) + (ch.discussionUnread || 0)
}

function avatarBg(ch: ChannelSummary) {
  return ch.type === 'PRIVATE'
    ? 'linear-gradient(135deg, #64748B, #475569)'
    : 'linear-gradient(135deg, #4F46E5, #7C3AED)'
}
</script>

<style scoped>
.channel-list { display: flex; flex-direction: column; height: 100%; overflow: hidden; }
.channel-list-header {
  padding: 12px 16px;
  border-bottom: 1px solid var(--border, #E5E7EB);
  display: flex; align-items: center; justify-content: space-between; flex-shrink: 0;
}
.channel-list-header h2 { font-size: 15px; font-weight: 600; margin: 0; }
.add-btn {
  width: 28px; height: 28px; border: none; background: transparent; border-radius: 6px;
  cursor: pointer; display: flex; align-items: center; justify-content: center;
  color: var(--text-secondary, #6B7280); transition: all 0.15s;
}
.add-btn:hover { background: var(--surface-3, #F3F4F6); color: var(--primary, #4F46E5); }
.add-btn svg { width: 18px; height: 18px; }
.square-entry {
  margin: 10px 12px 4px; padding: 8px 12px; border: 1px dashed var(--border, #D1D5DB);
  background: transparent; border-radius: 10px; cursor: pointer;
  display: flex; align-items: center; gap: 8px; font-size: 13px; font-family: inherit;
  color: var(--text-secondary, #6B7280); transition: all 0.15s; flex-shrink: 0;
}
.square-entry:hover { border-color: var(--primary, #4F46E5); color: var(--primary, #4F46E5); background: #EEF2FF; }
.square-entry svg { width: 16px; height: 16px; }
.channel-items { flex: 1; overflow-y: auto; padding: 4px 0 12px; }
.channel-item {
  width: 100%; display: flex; align-items: center; gap: 10px; padding: 10px 12px;
  border: none; background: transparent; cursor: pointer; font-family: inherit; text-align: left;
  border-left: 3px solid transparent; transition: all 0.15s;
}
.channel-item:hover { background: var(--surface-2, #F9FAFB); }
.channel-item.active { background: #EEF2FF; border-left-color: var(--primary, #4F46E5); }
.channel-avatar {
  width: 40px; height: 40px; border-radius: 12px; flex-shrink: 0;
  display: flex; align-items: center; justify-content: center;
  color: white; font-size: 15px; font-weight: 600;
}
.channel-info { flex: 1; min-width: 0; }
.channel-name { display: flex; align-items: center; gap: 4px; font-size: 13px; font-weight: 600; color: var(--text-primary, #111827); }
.channel-name-text { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.channel-tag { flex-shrink: 0; }
.channel-sub { font-size: 11px; color: var(--text-secondary, #6B7280); margin-top: 2px; }
.badge {
  background: var(--danger, #EF4444); color: white; font-size: 10px; font-weight: 600;
  padding: 1px 6px; border-radius: 10px; flex-shrink: 0;
}
.empty { text-align: center; color: var(--text-secondary, #6B7280); padding: 24px 16px; font-size: 13px; line-height: 1.8; }
</style>

<template>
  <div class="member-panel">
    <div class="member-panel-header">
      <strong>频道成员（{{ members.length }}）</strong>
      <el-button size="small" @click="refresh">刷新</el-button>
    </div>
    <div v-if="loading" class="member-loading"><span class="loading-spinner"></span></div>
    <div v-else class="member-items">
      <div v-for="member in members" :key="member.id" class="member-row">
        <UserCard :user-id="member.userId" :name="displayName(member)" :avatar="member.avatar" :robot="isRobot(member)" :disabled="member.userId === myUserId">
          <div class="member-avatar" :style="{ background: avatarBg(member) }"><AvatarImage :src="member.avatar">{{ displayName(member)[0] }}</AvatarImage></div>
        </UserCard>
        <div class="member-info">
          <div class="member-name">
            {{ displayName(member) }}
            <el-tag v-if="member.role === 'OWNER'" size="small" type="warning">频道主</el-tag>
            <el-tag v-else-if="member.role === 'ADMIN'" size="small" type="success">管理员</el-tag>
            <el-tag v-if="isRobot(member)" size="small" type="info">机器人</el-tag>
          </div>
          <div class="member-sub">{{ member.username || '—' }}</div>
        </div>
        <div v-if="memberActions(member).length" class="member-actions">
          <el-dropdown trigger="click" @command="cmd => runAction(member, cmd)">
            <button type="button" class="member-more" aria-label="成员操作" title="成员操作">
              <MoreFilled aria-hidden="true" />
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-for="action in memberActions(member)" :key="cmdKey(action, member)"
                  :command="action.command">{{ action.label }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </div>
      <div v-if="!members.length" class="member-empty">暂无成员</div>
    </div>
    <div class="member-footer">
      <el-button v-if="canLeave" type="danger" plain size="small" @click="leave">退出频道</el-button>
      <span v-else class="member-footer-hint">你是频道主，转让或解散请在「频道设置」操作</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import AvatarImage from '@/components/AvatarImage.vue'
import UserCard from '@/components/UserCard.vue'
import { computed, onMounted, ref } from 'vue'
import { MoreFilled } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useChannelStore } from '@/stores/channel'
import type { ChannelMember } from '@/types'

const channelStore = useChannelStore()
const channel = computed(() => channelStore.currentChannel)
const members = computed(() => channelStore.members)
const loading = ref(false)
const myUserId = Number(localStorage.getItem('userId'))
const isOwner = computed(() => channel.value?.role === 'OWNER')
const isManager = computed(() => channel.value?.role === 'OWNER' || channel.value?.role === 'ADMIN')
const canLeave = computed(() => !!channel.value && !isOwner.value)

const ROLE_LEVEL: Record<string, number> = { OWNER: 3, ADMIN: 2, MEMBER: 1 }

onMounted(refresh)

async function refresh() {
  if (!channel.value) return
  loading.value = true
  try {
    await channelStore.fetchMembers(channel.value.id)
  } catch { /* 请求层提示 */ } finally {
    loading.value = false
  }
}

function isRobot(member: ChannelMember) {
  return member.userRole === 'ROBOT'
}

function displayName(member: ChannelMember) {
  return member.nickname || member.username || `用户${member.userId}`
}

function avatarBg(member: ChannelMember) {
  if (isRobot(member)) return 'linear-gradient(135deg, #10B981, #059669)'
  const colors = ['#DBEAFE', '#D1FAE5', '#FCE7F3', '#FEF3C7', '#FEE2E2', '#F3E8FF']
  return colors[(member.username || String(member.userId)).charCodeAt(0) % colors.length]
}

interface MemberAction { command: string; label: string }

function memberActions(member: ChannelMember): MemberAction[] {
  const actions: MemberAction[] = []
  if (!isManager.value || member.userId === myUserId || member.role === 'OWNER') return actions
  const myLevel = ROLE_LEVEL[channel.value?.role || 'MEMBER'] || 1
  const targetLevel = ROLE_LEVEL[member.role] || 1
  if (myLevel > targetLevel) actions.push({ command: 'remove', label: '移出频道' })
  if (isOwner.value && !isRobot(member)) {
    actions.push(member.role === 'ADMIN'
      ? { command: 'unsetAdmin', label: '取消管理员' }
      : { command: 'setAdmin', label: '设为管理员' })
    actions.push({ command: 'transfer', label: '转让频道主' })
  }
  return actions
}

function cmdKey(action: MemberAction, member: ChannelMember) {
  return `${action.command}:${member.userId}`
}

async function runAction(member: ChannelMember, command: string) {
  if (!channel.value) return
  const channelId = channel.value.id
  try {
    if (command === 'remove') {
      await ElMessageBox.confirm(
        `将「${displayName(member)}」移出频道？对方仍可重新申请加入。`,
        '移出成员', { type: 'warning', confirmButtonText: '移出', cancelButtonText: '取消' })
      await channelStore.removeMember(channelId, member.userId)
      ElMessage.success('已移出频道')
    } else if (command === 'setAdmin') {
      await channelStore.setAdmin(channelId, member.userId, true)
      ElMessage.success(`「${displayName(member)}」已成为管理员`)
    } else if (command === 'unsetAdmin') {
      await channelStore.setAdmin(channelId, member.userId, false)
      ElMessage.success('已取消管理员')
    } else if (command === 'transfer') {
      await ElMessageBox.confirm(
        `将频道主转让给「${displayName(member)}」？转让后你将变普通成员。`,
        '转让频道主', { type: 'warning', confirmButtonText: '确认转让', cancelButtonText: '取消' })
      await channelStore.transferOwnership(channelId, member.userId)
      ElMessage.success('频道主已转让')
    }
  } catch (e) {
    if (e !== 'cancel') { /* 请求层已提示 */ }
  }
}

async function leave() {
  if (!channel.value) return
  try {
    await ElMessageBox.confirm(`退出「${channel.value.name}」？频道消息将不再可见。`,
      '退出频道', { type: 'warning', confirmButtonText: '退出', cancelButtonText: '取消' })
    await channelStore.leaveChannel(channel.value.id)
    ElMessage.success('已退出频道')
  } catch (e) {
    if (e !== 'cancel') { /* 请求层已提示 */ }
  }
}
</script>

<style scoped>
.member-panel { display: flex; flex-direction: column; min-height: 320px; }
.member-panel-header {
  display: flex; align-items: center; justify-content: space-between;
  padding: 0 0 12px; border-bottom: 1px solid var(--border);
}
.member-loading { display: flex; justify-content: center; padding: 40px; }
.member-items { flex: 1; overflow-y: auto; max-height: 380px; padding: 6px 0; }
.member-row { display: flex; align-items: center; gap: 10px; padding: 8px 4px; border-radius: 10px; }
.member-row:hover { background: var(--surface-2); }
.member-avatar {
  width: 36px; height: 36px; border-radius: 50%; flex-shrink: 0;
  display: flex; align-items: center; justify-content: center;
  color: white; font-size: 13px; font-weight: 600;
}
.member-info { flex: 1; min-width: 0; }
.member-name { font-size: 13px; font-weight: 600; color: var(--text-primary); display: flex; align-items: center; gap: 5px; }
.member-sub { font-size: 11px; color: var(--text-secondary); margin-top: 1px; }
.member-more {
  width: 28px; height: 28px; border: none; background: transparent; border-radius: 6px;
  cursor: pointer; color: var(--text-secondary); display: flex; align-items: center; justify-content: center;
}
.member-more:hover { background: var(--surface-3); color: var(--text-primary); }
.member-empty { text-align: center; color: var(--text-secondary); padding: 32px; font-size: 13px; }
.member-footer { padding-top: 12px; border-top: 1px solid var(--border); text-align: center; }
.member-footer-hint { font-size: 11px; color: var(--text-muted); }
.loading-spinner {
  display: inline-block; width: 18px; height: 18px;
  border: 2px solid var(--border); border-top-color: var(--primary);
  border-radius: 50%; animation: spin 0.8s linear infinite;
}
@keyframes spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }
</style>

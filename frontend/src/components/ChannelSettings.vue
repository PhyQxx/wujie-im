<template>
  <div v-if="channel" class="settings-panel">
    <div class="settings-column">
      <section v-if="isOwner" class="settings-section">
        <h4>频道资料</h4>
        <el-form label-width="80px" label-position="left">
          <el-form-item label="频道头像">
            <el-avatar :size="44" :src="channel.avatar">{{ channel.name[0] }}</el-avatar>
            <AvatarUpload class="avatar-upload" :key="channel.id" :target-id="channel.id" :save="saveAvatar" />
          </el-form-item>
          <el-form-item label="名称">
            <el-input v-model="profileForm.name" maxlength="30" />
          </el-form-item>
          <el-form-item label="简介">
            <el-input v-model="profileForm.description" type="textarea" :rows="2" maxlength="200" />
          </el-form-item>
          <el-form-item v-if="channel.type === 'PUBLIC'" label="频道分类">
            <el-select v-model="profileForm.category" aria-label="频道分类">
              <el-option v-for="item in channelCategories" :key="item.value" v-bind="item" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="channel.type === 'PUBLIC'" label="加入审批" class="audit-field">
            <el-switch v-model="profileAuditOn" />
            <span class="section-hint">{{ profileAuditOn ? '新成员需管理员审批' : '任何人可直接加入' }}</span>
          </el-form-item>
        </el-form>
        <el-button type="primary" size="small" :loading="savingProfile" @click="saveProfile">保存资料</el-button>
      </section>

      <section v-if="isManager" class="settings-section">
        <h4>频道公告</h4>
        <el-input v-model="announcementDraft" type="textarea" :rows="3" maxlength="500" show-word-limit
          placeholder="发布频道公告，全体成员可见" />
        <div class="section-actions">
          <el-button type="primary" size="small" :loading="savingAnnouncement" @click="saveAnnouncement">保存公告</el-button>
          <el-button v-if="announcementDraft !== (channel.announcement || '')" size="small" text
            @click="announcementDraft = channel.announcement || ''">还原</el-button>
        </div>
      </section>
    </div>
    <div class="settings-column">
      <section v-if="isManager" class="settings-section">
        <h4>加入申请（{{ joinRequests.length }}）</h4>
        <div v-if="joinRequestsLoading" class="section-loading"><span class="loading-spinner"></span></div>
        <div v-else-if="joinRequests.length" class="settings-list">
          <div v-for="req in joinRequests" :key="req.id" class="join-request-row">
            <div class="join-request-info">
              <div class="join-request-name">{{ req.username || `用户${req.userId}` }}</div>
              <div class="join-request-reason">{{ req.reason || '未填写申请理由' }}</div>
            </div>
            <div class="join-request-actions">
              <el-button size="small" type="primary" :disabled="channel.status === 'SUSPENDED'" :loading="handlingId === req.id" @click="handle(req, 'agree')">同意</el-button>
              <el-button size="small" :loading="handlingId === req.id" @click="handle(req, 'reject')">拒绝</el-button>
            </div>
          </div>
        </div>
        <div v-else class="section-empty">暂无待处理的加入申请</div>
      </section>

      <section v-if="isManager && channel.inviteCode" class="settings-section">
        <h4>邀请链接</h4>
        <div class="invite-row">
          <code class="invite-code">{{ inviteLink }}</code>
          <el-button size="small" @click="copyInvite">复制</el-button>
          <el-button v-if="isOwner" size="small" :loading="regenerating" @click="regenerateInvite">重置</el-button>
        </div>
        <p class="section-hint">{{ channel.status === 'SUSPENDED' ? '频道恢复后，有效邀请链接可继续使用。' : '持链接的用户可加入频道，重置会使旧链接失效。' }}</p>
      </section>

      <section v-if="isOwner" class="settings-section">
        <h4>频道机器人（{{ robots.length }}）</h4>
        <div v-if="robots.length" class="settings-list">
          <div v-for="robot in robots" :key="robot.userId" class="robot-row">
            <div class="member-avatar robot-avatar">🤖</div>
            <div class="robot-name">{{ robot.nickname || robot.username || `机器人${robot.userId}` }}</div>
            <el-button size="small" @click="removeRobot(robot)">移除</el-button>
          </div>
        </div>
        <div class="section-actions">
          <el-select v-model="robotToAdd" placeholder="选择要入驻的机器人" size="small" class="robot-select">
            <el-option v-for="r in availableRobots" :key="r.id" :value="r.id" :label="r.name" />
          </el-select>
          <el-button type="primary" size="small" :disabled="!robotToAdd || addingRobot || channel.status === 'SUSPENDED'" :loading="addingRobot" @click="addRobot">添加入驻</el-button>
        </div>
      </section>

      <section v-if="isOwner" class="settings-section danger-section">
        <h4>危险操作</h4>
        <el-button type="danger" size="small" @click="dissolve">解散频道</el-button>
        <p class="section-hint">解散后所有成员的频道会话将被移除，且无法恢复。</p>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import AvatarUpload from './AvatarUpload.vue'
import { useChannelStore } from '@/stores/channel'
import { channelCategories } from '@/utils/channelCategories'
import { useRobotStore } from '@/stores/robot'
import type { ChannelMember, Robot } from '@/types'

interface JoinRequestRow {
  id: number
  channelId: number
  userId: number
  reason?: string
  status?: string
  username?: string
}

const channelStore = useChannelStore()
const robotStore = useRobotStore()
const channel = computed(() => channelStore.currentChannel)
const isOwner = computed(() => channel.value?.role === 'OWNER')
const isManager = computed(() => channel.value?.role === 'OWNER' || channel.value?.role === 'ADMIN')
const inviteLink = computed(() =>
  channel.value?.inviteCode ? `${location.origin}/channel/join/${channel.value.inviteCode}` : '')

const profileForm = ref({ name: '', description: '', category: 'OTHER' })
const profileAuditOn = ref(false)
const savingProfile = ref(false)
const announcementDraft = ref('')
const savingAnnouncement = ref(false)
const joinRequests = ref<JoinRequestRow[]>([])
const joinRequestsLoading = ref(false)
const handlingId = ref<number>()
const regenerating = ref(false)
const robotToAdd = ref<number>()
const addingRobot = ref(false)
const robots = ref<ChannelMember[]>([])
const availableRobots = computed(() => robotStore.robots.filter(r => r.status === 'ACTIVE'))

watch(() => channel.value?.id, () => {
  const ch = channel.value
  profileForm.value = { name: ch?.name || '', description: ch?.description || '', category: ch?.category || 'OTHER' }
  profileAuditOn.value = ch?.needAudit === 1
  announcementDraft.value = ch?.announcement || ''
  void loadJoinRequests()
}, { immediate: true })

onMounted(() => { void robotStore.fetchRobots().catch(() => {}) })

function loadRobots() {
  if (!channel.value) return
  robots.value = channelStore.members.filter(m => m.userRole === 'ROBOT')
}

watch(() => channelStore.members, loadRobots, { deep: true })

function saveAvatar(id: number, avatar: string) {
  return channelStore.updateChannelAvatar(id, avatar)
}

async function saveProfile() {
  if (!channel.value) return
  const name = profileForm.value.name.trim()
  if (!name) {
    ElMessage.warning('频道名称不能为空')
    return
  }
  savingProfile.value = true
  try {
    await channelStore.updateChannel(channel.value.id, {
      name,
      description: profileForm.value.description.trim(),
      category: channel.value.type === 'PUBLIC' ? profileForm.value.category : undefined,
      needAudit: profileAuditOn.value ? 1 : 0
    })
    ElMessage.success('频道资料已保存')
  } catch { /* 请求层提示 */ } finally {
    savingProfile.value = false
  }
}

async function saveAnnouncement() {
  if (!channel.value) return
  savingAnnouncement.value = true
  try {
    await channelStore.updateAnnouncement(channel.value.id, announcementDraft.value.trim())
    ElMessage.success('公告已发布')
  } catch { /* 请求层提示 */ } finally {
    savingAnnouncement.value = false
  }
}

async function loadJoinRequests() {
  if (!channel.value || !isManager.value) return
  joinRequestsLoading.value = true
  try {
    joinRequests.value = await channelStore.fetchJoinRequests(channel.value.id)
  } catch { /* 请求层提示 */ } finally {
    joinRequestsLoading.value = false
  }
}

async function handle(req: JoinRequestRow, action: 'agree' | 'reject') {
  handlingId.value = req.id
  try {
    await channelStore.handleJoinRequest(req.id, action)
    joinRequests.value = joinRequests.value.filter(row => row.id !== req.id)
    ElMessage.success(action === 'agree' ? '已同意加入' : '已拒绝申请')
  } catch { /* 请求层提示 */ } finally {
    handlingId.value = undefined
  }
}

async function copyInvite() {
  try {
    await navigator.clipboard.writeText(inviteLink.value)
    ElMessage.success('邀请链接已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择复制')
  }
}

async function regenerateInvite() {
  if (!channel.value) return
  try {
    await ElMessageBox.confirm('重置后旧邀请链接立即失效，确定重置？', '重置邀请链接',
      { type: 'warning', confirmButtonText: '重置', cancelButtonText: '取消' })
  } catch { return }
  regenerating.value = true
  try {
    await channelStore.regenerateInviteCode(channel.value.id)
    ElMessage.success('邀请链接已重置')
  } catch { /* 请求层提示 */ } finally {
    regenerating.value = false
  }
}

async function addRobot() {
  if (!channel.value || !robotToAdd.value) return
  addingRobot.value = true
  try {
    await channelStore.addRobot(channel.value.id, robotToAdd.value)
    await channelStore.fetchMembers(channel.value.id)
    robotToAdd.value = undefined
    ElMessage.success('机器人已入驻频道')
  } catch { /* 请求层提示 */ } finally {
    addingRobot.value = false
  }
}

async function removeRobot(robot: ChannelMember) {
  if (!channel.value) return
  try {
    await ElMessageBox.confirm(`将机器人移出频道？`, '移除机器人',
      { type: 'warning', confirmButtonText: '移除', cancelButtonText: '取消' })
    await channelStore.removeMember(channel.value.id, robot.userId)
    ElMessage.success('机器人已移出')
  } catch (e) {
    if (e !== 'cancel') { /* 请求层已提示 */ }
  }
}

async function dissolve() {
  if (!channel.value) return
  try {
    await ElMessageBox.confirm(
      `解散「${channel.value.name}」？所有成员的频道会话将被移除且无法恢复。`,
      '解散频道', { type: 'warning', confirmButtonText: '解散', cancelButtonText: '取消' })
  } catch { return }
  try {
    await channelStore.dissolveChannel(channel.value.id)
    ElMessage.success('频道已解散')
  } catch { /* 请求层已提示 */ }
}
</script>

<style scoped>
.avatar-upload {
  margin-left: 12px;
}

.settings-panel { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.settings-column { display: flex; flex-direction: column; gap: 14px; min-width: 0; }
.settings-section { border: 1px solid var(--border, #E5E7EB); border-radius: 12px; padding: 14px 16px; }
.settings-section h4 { margin: 0 0 10px; font-size: 13px; color: var(--text-primary, #111827); }
.settings-section :deep(.el-form-item) { margin-bottom: 14px; }
.audit-field .section-hint { margin: 0 0 0 8px; }
.section-hint { font-size: 11px; color: var(--text-muted, #9CA3AF); margin: 6px 0 0; }
.section-actions { display: flex; align-items: center; gap: 8px; margin-top: 10px; }
.settings-list { max-height: min(180px, 22dvh); overflow-y: auto; }
.section-loading { display: flex; justify-content: center; padding: 20px; }
.section-empty { font-size: 12px; color: var(--text-secondary, #6B7280); padding: 8px 0; }
.invite-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.invite-code {
  flex: 1; min-width: 0; font-size: 12px; padding: 6px 10px;
  background: var(--surface-2, #F9FAFB); border: 1px solid var(--border, #E5E7EB);
  border-radius: 8px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.join-request-row { display: flex; align-items: center; gap: 10px; padding: 8px 0; }
.join-request-row + .join-request-row { border-top: 1px solid var(--border, #E5E7EB); }
.join-request-info { flex: 1; min-width: 0; }
.join-request-name { font-size: 13px; font-weight: 600; }
.join-request-reason { font-size: 12px; color: var(--text-secondary, #6B7280); margin-top: 2px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.join-request-actions { display: flex; gap: 6px; flex-shrink: 0; }
.robot-row { display: flex; align-items: center; gap: 10px; padding: 6px 0; }
.member-avatar {
  width: 32px; height: 32px; border-radius: 50%; flex-shrink: 0;
  display: flex; align-items: center; justify-content: center; font-size: 15px;
}
.robot-avatar { background: linear-gradient(135deg, #10B981, #059669); }
.robot-name { flex: 1; font-size: 13px; font-weight: 500; }
.robot-select { width: 220px; min-width: 0; }
.danger-section { border-color: #FECACA; background: #FEF2F2; }
.loading-spinner {
  display: inline-block; width: 16px; height: 16px;
  border: 2px solid var(--border, #E5E7EB); border-top-color: var(--primary, #4F46E5);
  border-radius: 50%; animation: spin 0.8s linear infinite;
}
@keyframes spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }
@media (max-width: 760px) {
  .settings-panel { grid-template-columns: minmax(0, 1fr); }
}
</style>

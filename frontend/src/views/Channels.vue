<template>
  <div class="channel-page" :class="{ 'show-channel': showChannelOnMobile && channelStore.currentChannel }">
    <div class="channel-sidebar">
      <ChannelList @select="selectChannel" @create="showCreate = true" />
    </div>
    <div class="channel-main">
      <template v-if="channelStore.currentChannel">
        <button type="button" class="channel-back" @click="showChannelOnMobile = false">返回频道列表</button>
        <div v-if="userStore.currentUser?.accountSetupRequired" class="channel-account-setup">
          <span>设置邮箱和密码，以便下次登录。</span>
          <router-link :to="{ name: 'Settings', query: { section: 'security' } }">完善账号</router-link>
        </div>
        <ChannelView :key="channelStore.currentChannelId ?? undefined" class="channel-content"
          @manage-members="showMembers = true" @manage-settings="showSettings = true" />
      </template>
      <div v-else-if="route.query.channel && !channelStore.loading" class="channel-empty">
        <p role="status">频道不可访问</p>
        <el-button @click="router.replace({ name: 'Channels' })">返回频道列表</el-button>
      </div>
      <div v-else class="channel-empty">
        <div class="channel-empty-icon">📢</div>
        <p>选择一个频道，或创建自己的频道</p>
        <el-button type="primary" @click="showCreate = true">新建频道</el-button>
      </div>
    </div>

    <el-dialog v-model="showCreate" title="新建频道" width="440px">
      <el-form label-width="80px">
        <el-form-item label="频道名称">
          <el-input v-model="createForm.name" maxlength="30" placeholder="频道名称" />
        </el-form-item>
        <el-form-item label="频道简介">
          <el-input v-model="createForm.description" type="textarea" :rows="2" maxlength="200"
            placeholder="一句话介绍这个频道（可选）" />
        </el-form-item>
        <el-form-item label="可见性">
          <el-radio-group v-model="createForm.type">
            <el-radio value="PUBLIC">公开（可被搜索）</el-radio>
            <el-radio value="PRIVATE">私密（仅邀请加入）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="createForm.type === 'PUBLIC'" label="加入审批">
          <el-switch v-model="auditOn" />
          <span class="audit-hint">{{ auditOn ? '新成员需管理员审批' : '任何人可直接加入' }}</span>
        </el-form-item>
        <el-form-item v-if="createForm.type === 'PUBLIC'" label="分类">
          <el-select v-model="createForm.category" aria-label="频道分类">
            <el-option v-for="item in channelCategories" :key="item.value" v-bind="item" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showCreate = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="createChannel">创建</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="showMembers" title="频道成员" width="440px">
      <ChannelMemberList v-if="channelStore.currentChannel" />
    </el-dialog>
    <el-dialog v-model="showSettings" title="频道设置" class="channel-settings-dialog"
      width="min(960px, calc(100vw - 24px))" top="clamp(12px, 3vh, 28px)" append-to-body>
      <ChannelSettings v-if="channelStore.currentChannel" :open="showSettings" />
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useChannelStore } from '@/stores/channel'
import { channelCategories } from '@/utils/channelCategories'
import { useUserStore } from '@/stores/user'
import ChannelList from '@/components/ChannelList.vue'
import ChannelView from '@/components/ChannelView.vue'
import ChannelMemberList from '@/components/ChannelMemberList.vue'
import ChannelSettings from '@/components/ChannelSettings.vue'
import type { ChannelSummary } from '@/types'

const channelStore = useChannelStore()
const userStore = useUserStore()
const route = useRoute()
const router = useRouter()
const showChannelOnMobile = ref(false)
const showCreate = ref(false)
const showMembers = ref(false)
const showSettings = ref(false)
const creating = ref(false)
const auditOn = ref(false)
const createForm = ref({ name: '', description: '', type: 'PUBLIC' as 'PUBLIC' | 'PRIVATE', category: 'OTHER' })

function routeMessageId(id: unknown) {
  return typeof id === 'string' && /^[1-9]\d*$/.test(id) ? id : undefined
}

watch([() => route.query.message, () => route.query.topic], ([message, topic]) => {
  channelStore.historyMessageId = routeMessageId(message)
  channelStore.topicMessageId = channelStore.historyMessageId ? undefined : routeMessageId(topic)
}, { immediate: true, flush: 'sync' })
onBeforeUnmount(() => {
  channelStore.historyMessageId = undefined
  channelStore.topicMessageId = undefined
})

const requestedChannel = computed(() => channelStore.channels.find(ch => String(ch.id) === route.query.channel)?.id)
watch([requestedChannel, () => route.query.channel], ([id, routeChannel]) => {
  if (id == null) {
    if (routeChannel) {
      channelStore.currentChannelId = null
      channelStore.members = []
    }
    return
  }
  channelStore.setCurrent(id, channelStore.topicMessageId ? 'discussion' : 'broadcast')
  showChannelOnMobile.value = true
}, { immediate: true })

watch(() => channelStore.currentChannelId, id => {
  if (id === null) {
    showMembers.value = false
    showSettings.value = false
  }
})

function selectChannel(ch: ChannelSummary) {
  if (channelStore.currentChannelId === ch.id) {
    channelStore.activeTab = 'broadcast'
    showChannelOnMobile.value = true
  }
  void router.replace({ name: 'Channels', query: { channel: String(ch.id) } })
}

async function createChannel() {
  const name = createForm.value.name.trim()
  if (!name) {
    ElMessage.warning('请输入频道名称')
    return
  }
  creating.value = true
  try {
    const created = await channelStore.createChannel({
      name,
      description: createForm.value.description.trim() || undefined,
      type: createForm.value.type,
      needAudit: createForm.value.type === 'PUBLIC' && auditOn.value ? 1 : 0,
      category: createForm.value.type === 'PUBLIC' ? createForm.value.category : undefined
    })
    showCreate.value = false
    createForm.value = { name: '', description: '', type: 'PUBLIC', category: 'OTHER' }
    auditOn.value = false
    ElMessage.success('频道创建成功')
    if (created?.id) selectChannel(created)
  } catch { /* 请求层提示 */ } finally {
    creating.value = false
  }
}
</script>

<style scoped>
.channel-page { display: flex; flex: 1; overflow: hidden; background: var(--surface-1, #fff); }
.channel-sidebar {
  width: 280px; border-right: 1px solid var(--border, #E5E7EB);
  background: var(--surface-1, #fff); flex-shrink: 0; overflow: hidden;
}
.channel-main { display: flex; flex: 1; flex-direction: column; min-width: 0; overflow: hidden; background: var(--surface-1, #fff); }
.channel-content { flex: 1; min-height: 0; }
.channel-account-setup {
  display: flex; flex-wrap: wrap; gap: 4px 12px; padding: 10px 16px; font-size: 13px;
  background: var(--surface-2, #F9FAFB); border-bottom: 1px solid var(--border, #E5E7EB);
  color: var(--text-secondary, #6B7280);
}
.channel-account-setup a { color: var(--primary, #4F46E5); }
.channel-back { display: none; }
.channel-empty {
  height: 100%; display: flex; flex-direction: column; align-items: center; justify-content: center;
  color: var(--text-secondary, #6B7280); gap: 8px;
}
.channel-empty-icon { font-size: 56px; }
.channel-empty p { font-size: 13px; margin: 0 0 8px; }
.audit-hint { margin-left: 10px; font-size: 12px; color: var(--text-secondary, #6B7280); }
:global(.channel-settings-dialog.el-dialog) {
  display: flex;
  flex-direction: column;
  max-height: calc(100dvh - var(--el-dialog-margin-top) - 12px);
  margin-bottom: 12px;
}
:global(.channel-settings-dialog .el-dialog__header) { flex-shrink: 0; }
:global(.channel-settings-dialog .el-dialog__body) {
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
}
@media (max-width: 700px) {
  .channel-sidebar { width: 100%; }
  .channel-main { display: none; }
  .show-channel .channel-sidebar { display: none; }
  .show-channel .channel-main { display: flex; }
  .channel-back {
    display: block; text-align: left; padding: 10px 16px; border: 0;
    background: var(--surface-2, #F9FAFB); color: var(--primary, #4F46E5); cursor: pointer;
  }
}
</style>

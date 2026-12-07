<template>
  <el-popover ref="cardRef" trigger="click" placement="top" :width="220" popper-class="user-card-popover" :disabled="disabled">
    <template #reference>
      <slot />
    </template>
    <div class="user-card">
      <div class="user-card-head">
        <div class="user-card-avatar" :style="avatarStyle">
          <AppIcon v-if="robot" name="robot" :size="20" />
          <AvatarImage v-else :src="avatar">{{ avatarText }}</AvatarImage>
        </div>
        <div class="user-card-name">{{ name }}</div>
        <el-tag v-if="robot" size="small" type="info">机器人</el-tag>
      </div>
      <el-button v-if="!hideChat" type="primary" size="small" class="user-card-chat" :loading="sending" @click="startChat">发私信</el-button>
    </div>
  </el-popover>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import AvatarImage from './AvatarImage.vue'
import AppIcon from './AppIcon.vue'
import { useConversationStore } from '@/stores/conversation'

const props = defineProps<{ userId: number; name: string; avatar?: string; robot?: boolean; disabled?: boolean; hideChat?: boolean }>()

const router = useRouter()
const conversationStore = useConversationStore()
const cardRef = ref<{ hide: () => void }>()
const sending = ref(false)

const avatarText = computed(() => props.name?.[0] || '?')
const avatarStyle = computed(() => props.robot ? { background: '#EEF2FF' } : undefined)

async function startChat() {
  if (sending.value) return
  sending.value = true
  try {
    const conv = await conversationStore.createConversation('SINGLE', props.userId)
    conversationStore.setCurrentConversation(conv)
    cardRef.value?.hide()
    router.push('/conversation')
  } catch {
    // 请求层已提示（如「对方不允许发起新的私聊」），停留在当前视图
  } finally {
    sending.value = false
  }
}
</script>

<style scoped>
.user-card { display: flex; flex-direction: column; gap: 10px; }
.user-card-head { display: flex; align-items: center; gap: 8px; min-width: 0; }
.user-card-avatar {
  width: 40px; height: 40px; border-radius: 50%; flex-shrink: 0;
  display: flex; align-items: center; justify-content: center;
  color: white; font-size: 15px; font-weight: 600;
  background: var(--primary);
}
.user-card-name {
  flex: 1; min-width: 0;
  font-size: 14px; font-weight: 600; color: var(--text-primary);
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.user-card-chat { align-self: flex-end; }
</style>

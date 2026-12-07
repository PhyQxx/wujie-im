<template>
  <div class="chat-list">
    <el-dropdown
      v-for="conv in filteredConversations"
      :key="conv.id"
      :ref="(instance: Element | ComponentPublicInstance | null) => rememberMenu(conv.id, instance)"
      class="chat-dropdown"
      trigger="contextmenu"
      :trigger-keys="['ContextMenu', 'ArrowDown']"
      placement="bottom-start"
      :popper-options="menuPoint?.id === conv.id ? pointerMenuOptions : undefined"
      :show-arrow="false"
      :persistent="false"
      @visible-change="menuVisibilityChanged(conv.id, $event)"
      @command="handleAction(conv, $event)"
    >
      <div
        class="chat-item"
        :class="{ active: currentId === conv.id, unread: conv.unreadCount > 0 }"
        @click="$emit('select', conv)"
        @keydown.enter.prevent="$emit('select', conv)"
        @contextmenu.capture="positionMenuAtPointer($event, conv.id)"
        @keydown.capture="handleMenuKey($event, conv.id)"
      >
        <div class="chat-avatar-wrap">
          <div class="chat-avatar" :style="{ background: getAvatarBg(conv) }">
            <AvatarImage :src="conv.groupInfo?.avatar || conv.targetUser?.avatar">{{ getInitial(conv) }}</AvatarImage>
          </div>
          <span v-if="conv.type === 'SINGLE'" class="online-dot" :class="{ online: conv.targetUser?.userStatus === 'ONLINE' }"></span>
        </div>
        <div class="chat-info">
          <div class="chat-name">
            {{ getName(conv) }}
            <el-tag v-if="conv.type === 'SINGLE' && conv.targetUser?.role === 'ROBOT'" size="small" type="success" style="margin-left:2px">AI</el-tag>
            <span v-if="conv.unreadCount > 0" class="badge">{{ conv.unreadCount > UNREAD_DISPLAY_MAX ? '99+' : conv.unreadCount }}</span>
          </div>
          <div class="chat-preview">{{ conv.lastMessageContent || '暂无消息' }}</div>
        </div>
        <div class="chat-meta">
          <span v-if="conversationPreference(conv.id).pinned || conversationPreference(conv.id).muted" class="chat-flags">
            <span v-if="conversationPreference(conv.id).pinned">已置顶</span>
            <span v-if="conversationPreference(conv.id).muted">免打扰</span>
          </span>
          <span class="chat-time">{{ formatTime(conv.lastMessageTime) }}</span>
        </div>
      </div>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item command="pin">{{ conversationPreference(conv.id).pinned ? '取消置顶' : '置顶' }}</el-dropdown-item>
          <el-dropdown-item command="mute">{{ conversationPreference(conv.id).muted ? '取消免打扰' : '免打扰' }}</el-dropdown-item>
          <el-dropdown-item v-if="conv.visibility === 'CLOSED'" command="reopen" divided>重新打开会话</el-dropdown-item>
          <el-dropdown-item v-else command="close" divided>关闭会话</el-dropdown-item>
          <el-dropdown-item command="delete" class="delete-conversation">删除会话</el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>
    <div v-if="!filteredConversations.length" class="empty">暂无会话</div>
  </div>
</template>

<script setup lang="ts">
import AvatarImage from '@/components/AvatarImage.vue'
import { computed, shallowRef, type ComponentPublicInstance } from 'vue'
import { ElMessage, ElMessageBox, type DropdownInstance } from 'element-plus'
import { conversationPreference, saveConversationPreference } from '@/utils/personalChatState'
import { UNREAD_DISPLAY_MAX } from '@/utils/tabTitle'
import { useConversationStore } from '@/stores/conversation'
import dayjs from 'dayjs'
import type { Conversation } from '@/types'

const props = defineProps<{ keyword?: string; filter?: string }>()
const emit = defineEmits<{
  (e: 'select', conv: Conversation): void
  (e: 'reopen', conv: Conversation): void
}>()

const conversationStore = useConversationStore()
const currentId = computed(() => conversationStore.currentConversation?.id)
const menus = new Map<number, DropdownInstance>()
let activeMenu: number | undefined
const menuPoint = shallowRef<{ id: number; x: number; y: number }>()
const pointerMenuOptions = computed(() => {
  const point = menuPoint.value
  if (!point) return
  return {
    modifiers: [
      {
        name: 'offset',
        options: {
          offset: ({ placement, reference }: { placement: string; reference: { height: number } }) => {
            // Both placements start at the row's left edge. Measure the vertical gap from the clicked point.
            const gap = 4
            return [point.x, placement === 'top-start' ? gap - point.y : point.y - reference.height + gap]
          }
        }
      },
      { name: 'flip', options: { fallbackPlacements: ['top-start'], flipVariations: false, padding: 8 } },
      { name: 'preventOverflow', options: { padding: 8, tether: false, altAxis: true } }
    ]
  }
})

function rememberMenu(id: number, instance: Element | ComponentPublicInstance | null) {
  if (instance) menus.set(id, instance as DropdownInstance)
  else menus.delete(id)
}

function menuVisibilityChanged(id: number, visible: boolean) {
  if (!visible) {
    if (id === activeMenu) activeMenu = undefined
    return
  }
  const previous = activeMenu
  activeMenu = id
  if (previous !== undefined && previous !== id) menus.get(previous)?.handleClose()
}

const filteredConversations = computed(() => {
  let list = conversationStore.conversations
    .filter(c => c.type !== 'CHANNEL')
    .filter(c => (c.visibility === 'CLOSED') === (props.filter === 'closed'))

  // Filter by tab
  if (props.filter === 'unread') {
    list = list.filter(c => c.unreadCount > 0)
  } else if (props.filter === 'group') {
    list = list.filter(c => c.type === 'GROUP')
  }

  // Filter by keyword
  const kw = props.keyword?.toLowerCase() || ''
  if (kw) {
    list = list.filter(c => getName(c).toLowerCase().includes(kw))
  }

  return [...list].sort((a, b) => Number(!!conversationPreference(b.id).pinned) - Number(!!conversationPreference(a.id).pinned))
})

function positionMenuAtPointer(event: MouseEvent, id: number) {
  const bounds = (event.currentTarget as HTMLElement).getBoundingClientRect()
  menuPoint.value = { id, x: event.clientX - bounds.left, y: event.clientY - bounds.top }
  if (id === activeMenu) {
    event.preventDefault()
    event.stopImmediatePropagation()
  }
}

function handleMenuKey(event: KeyboardEvent, id: number) {
  const shiftF10 = event.key === 'F10' && event.shiftKey
  if (!shiftF10 && event.code !== 'ArrowDown' && event.code !== 'ContextMenu') return
  if (menuPoint.value?.id === id) menuPoint.value = undefined
  if (!shiftF10) return
  event.preventDefault()
  menus.get(id)?.handleOpen()
}

const pending = new Set<number>()
async function handleAction(conversation: Conversation, action: unknown) {
  const preference = conversationPreference(conversation.id)
  if (action === 'pin') {
    saveConversationPreference(conversation.id, { pinned: !preference.pinned })
    return
  }
  if (action === 'mute') {
    saveConversationPreference(conversation.id, { muted: !preference.muted })
    return
  }
  if (pending.has(conversation.id)) return
  pending.add(conversation.id)
  try {
    if (action === 'delete') {
      await ElMessageBox.confirm(
        `删除「${getName(conversation)}」后，你的聊天记录将被清空且无法恢复。其他成员仍可查看自己的记录。`,
        '删除会话',
        { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
      )
      await conversationStore.changeVisibility(conversation, 'DELETED')
      ElMessage.success('会话已删除')
    } else if (action === 'close') {
      await conversationStore.changeVisibility(conversation, 'CLOSED')
      ElMessage.success('已关闭，可在「已关闭」中重新打开')
    } else if (action === 'reopen') {
      emit('reopen', conversation)
    }
  } catch {
    // The request layer displays failures.
  } finally {
    pending.delete(conversation.id)
  }
}

function getName(conv: Conversation) {
  if (conv.type === 'SELF') return '传给自己'
  if (conv.type === 'GROUP') return conv.groupInfo?.name || '群组'
  return conv.targetUser?.nickname || conv.targetUser?.username || '用户'
}

function getInitial(conv: Conversation) {
  return getName(conv)?.[0] || '?'
}

function getAvatarBg(conv: Conversation) {
  if (conv.type === 'GROUP') {
    return 'linear-gradient(135deg, var(--primary), #7C3AED)'
  }
  const colors = ['#DBEAFE', '#D1FAE5', '#FCE7F3', '#FEF3C7', '#FEE2E2', '#F3E8FF']
  const name = getName(conv)
  const idx = (name.charCodeAt(0) || 0) % colors.length
  const colorMap: Record<string, string> = { '#DBEAFE': '#2563EB', '#D1FAE5': '#059669', '#FCE7F3': '#DB2777', '#FEF3C7': '#D97706', '#FEE2E2': '#DC2626', '#F3E8FF': '#7C3AED' }
  const bg = colors[idx]
  return bg
}

function getAvatarTextColor(conv: Conversation) {
  if (conv.type === 'GROUP') return 'white'
  const colors = ['#DBEAFE', '#D1FAE5', '#FCE7F3', '#FEF3C7', '#FEE2E2', '#F3E8FF']
  const name = getName(conv)
  const idx = (name.charCodeAt(0) || 0) % colors.length
  const colorMap: Record<string, string> = { '#DBEAFE': '#2563EB', '#D1FAE5': '#059669', '#FCE7F3': '#DB2777', '#FEF3C7': '#D97706', '#FEE2E2': '#DC2626', '#F3E8FF': '#7C3AED' }
  return colorMap[colors[idx]] || '#666'
}

function formatTime(time?: string) {
  if (!time) return ''
  const d = dayjs(time)
  const now = dayjs()
  if (d.isSame(now, 'day')) return d.format('HH:mm')
  if (d.isSame(now.subtract(1, 'day'), 'day')) return '昨天'
  return d.format(d.isSame(now, 'year') ? 'MM/DD' : 'YYYY/MM/DD')
}
</script>

<style scoped>
.chat-dropdown { display: block; }
.chat-flags { display: flex; gap: 4px; font-size: 10px; color: var(--text-secondary); }
.delete-conversation { color: var(--el-color-danger); }
.chat-list { flex: 1; overflow-y: auto; }
.chat-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  cursor: pointer;
  border-left: 3px solid transparent;
  transition: all 0.15s;
}
.chat-item:hover { background: var(--surface-2); }
.chat-item.active { background: #EEF2FF; border-left-color: var(--primary); }
.chat-avatar-wrap { position: relative; flex-shrink: 0; }
.chat-avatar {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  font-weight: 600;
  color: white;
}
.online-dot {
  position: absolute;
  bottom: 1px;
  right: 1px;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  border: 2px solid var(--surface-1);
}
.online { background: var(--success); }
.offline { background: var(--text-secondary); }
.chat-info { flex: 1; min-width: 0; }
.chat-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
  display: flex;
  align-items: center;
  gap: 4px;
}
.chat-name .badge {
  background: var(--danger);
  color: white;
  font-size: 10px;
  font-weight: 600;
  padding: 1px 5px;
  border-radius: 10px;
}
.chat-preview {
  font-size: 12px;
  color: var(--text-secondary);
  margin-top: 2px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.chat-meta {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
  flex-shrink: 0;
}
.chat-time { font-size: 10px; color: var(--text-secondary); }
.chat-item.unread .chat-time { color: var(--primary); font-weight: 600; }
.empty { text-align: center; color: var(--text-muted); padding: 32px; font-size: 13px; }
</style>

<template>
  <div v-if="isSystemMessage" class="message-row system" role="status">
    <div class="system-notice">
      <span class="system-badge">系统</span>
      <span class="system-content">{{ message.content }}</span>
      <span v-if="message.createTime" class="system-time">{{ formatTime(message.createTime) }}</span>
    </div>
  </div>
  <div v-else ref="messageRow" tabindex="0" class="message-row" :class="[isMine ? 'outgoing' : 'incoming', { ai: isAiMessage, mention: isMentionedMe, 'sticker-row': message.contentType==='STICKER' && !message.recall }]"
    @pointerenter="positionActions" @mouseenter="positionActions" @focusin="positionActions" @pointerleave="onPointerLeave">
    <el-dialog v-model="showForward" title="转发消息" width="min(400px, 92vw)" append-to-body>
      <el-select v-model="forwardTarget" placeholder="选择会话" style="width:100%">
        <el-option v-for="conv in conversationStore.conversations" :key="conv.id" :value="conv.id" :label="conv.groupInfo?.name || conv.targetUser?.nickname || conv.targetUser?.username || String(conv.id)" />
      </el-select>
      <template #footer><el-button @click="showForward = false">取消</el-button><el-button type="primary" :loading="forwarding" :disabled="!forwardTarget" @click="forwardMessage">确认转发</el-button></template>
    </el-dialog>
    <input v-if="selection && transferable" class="message-selection" type="checkbox" :checked="selected"
      aria-label="选择消息" @change="$emit('toggle')" />
    <el-dialog v-if="previewUrl" v-model="previewOpen" title="图片预览" width="min(800px, 94vw)" append-to-body @closed="closePreview">
      <img :src="previewUrl" alt="聊天图片" class="managed-preview" />
    </el-dialog>
    <UserCard :user-id="message.senderId" :name="cardUserName" :avatar="senderAvatar" :robot="senderIsRobot" :disabled="!canOpenUserCard" :hide-chat="hideChatInSingle">
      <div class="msg-avatar" :style="avatarStyle">
        <AppIcon v-if="isAiMessage" name="robot" :size="18" />
        <AvatarImage v-else :src="senderAvatar">{{ avatarText }}</AvatarImage>
      </div>
    </UserCard>
    <div ref="messageBody" class="msg-body">
      <div v-if="showSenderName" class="msg-sender">
        <span v-if="isAiMessage" class="ai-badge">AI</span>
        <span v-if="isAtAll" class="at-all-badge">@全体</span>
        {{ senderName }}
      </div>
      <div ref="messageBubble" class="msg-bubble">
        <small v-if="isForwarded">转发消息</small>
        <div v-if="message.recall" class="recalled">消息已撤回</div>
        <template v-else>
          <StickerChatMessage v-if="message.contentType==='STICKER'" :message="message" :conversation="displayConversation" />
          <details v-else-if="forwardedItems.length" class="merged-forward">
            <summary>{{ message.content }}</summary>
            <article v-for="(item, index) in forwardedItems" :key="index">
              <small>{{ item.sender }} · {{ formatTime(item.time) }}</small>
              <StickerChatMessage v-if="Number.isInteger(item.stickerOrdinal)" :message="message" :conversation="displayConversation"
                :ordinal="item.stickerOrdinal" :text="item.text" :pack-id="item.stickerPackId" merged />
              <p v-else>{{ item.text }}</p>
            </article>
          </details>
          <template v-else-if="managedAttachments.length">
            <div v-if="message.contentType === 'TEXT' && message.content" class="text-msg" v-html="safeHtml(renderMarkdown(message.content))" />
          </template>
          <!-- 混合内容（图文混合） -->
          <template v-else-if="contentBlocks.length > 1">
            <div v-for="(block, idx) in contentBlocks" :key="idx" class="content-block">
              <div v-if="block.type === 'text'" class="text-msg" v-html="safeHtml(renderMarkdown(block.content || ''))" @click="handleContentClick" />
              <div v-else-if="block.type === 'image'" class="image-msg">
                <el-image :src="block.url" :preview-src-list="[block.url]" fit="cover" class="msg-image" preview-teleported>
                  <template #placeholder>
                    <div class="image-placeholder">
                      <div class="loading-spinner"></div>
                    </div>
                  </template>
                  <template #error>
                    <div class="image-error">图片加载失败</div>
                  </template>
                </el-image>
              </div>
            </div>
          </template>
          <!-- 单条图片（contentType为IMAGE或content是图片JSON） -->
          <div v-else-if="message.contentType === 'IMAGE' || isSingleImageBlock" class="image-msg">
            <el-image v-if="message.content.startsWith('http')" :src="message.content" :preview-src-list="[message.content]" fit="cover" class="msg-image" preview-teleported>
              <template #placeholder>
                <div class="image-placeholder">
                  <div class="loading-spinner"></div>
                </div>
              </template>
              <template #error>
                <div class="image-error">图片加载失败</div>
              </template>
            </el-image>
            <el-image v-else-if="message.content.startsWith('[')" :src="getImageUrlFromJson(message.content)" :preview-src-list="[getImageUrlFromJson(message.content)]" fit="cover" class="msg-image" preview-teleported>
              <template #placeholder>
                <div class="image-placeholder">
                  <div class="loading-spinner"></div>
                </div>
              </template>
              <template #error>
                <div class="image-error">图片加载失败</div>
              </template>
            </el-image>
          </div>
          <!-- 单条文件 -->
          <div v-else-if="message.contentType === 'FILE'" class="file-msg">
            <a v-if="safeHttpLink(message.content)" :href="safeHttpLink(message.content)" target="_blank" rel="noopener noreferrer">{{ messageMeta.filename || '打开文件' }}</a>
            <span v-else>{{ messageMeta.filename || message.content }}</span>
            <small v-if="messageMeta.size"> · {{ fileSize(Number(messageMeta.size)) }}</small>
          </div>
          <pre v-else-if="message.contentType === 'CODE' && props.stream === 'BROADCAST'" class="broadcast-code"><code>{{ message.content }}</code></pre>
          <!-- 纯文本/Markdown -->
          <div v-else class="text-msg" v-html="safeHtml(renderMarkdown(message.content))" @click="handleContentClick" />
          <div v-for="(asset, i) in managedAttachments" :key="asset.id + ':' + i" class="managed-asset">
            <strong>{{ asset.name }}</strong><small>{{ fileSize(asset.size) }}</small>
            <el-button v-if="asset.kind === 'IMAGE'" link @click="openAsset(asset, true)">预览</el-button>
            <el-button link @click="openAsset(asset, false)">下载</el-button>
          </div>
        </template>
      </div>
      <div v-if="message.reactions?.length && !message.recall" class="reaction-row" role="group" aria-label="消息回应">
        <button v-for="agg in message.reactions" :key="agg.emoji" type="button" class="reaction-chip"
          :class="{ mine: agg.userIds?.includes(myUserId) }" :aria-label="`回应 ${agg.emoji}`" @click.stop="emit('react', agg.emoji)">
          {{ agg.emoji }}<span v-if="agg.count" class="reaction-count">{{ agg.count }}</span>
        </button>
      </div>
      <router-link v-if="creditRequired && !message.recall" class="credit-link"
        :to="{ name: 'Settings', query: { section: 'ai-credits' } }">签到或做任务获取额度</router-link>
      <!-- 回复引用内容 -->
      <div v-if="message.replyId" class="reply-quote">
        <span class="reply-arrow">↳</span> {{ message.replyContent || '引用消息不存在' }}
      </div>
      <div v-if="messageActions.length || showReactPicker" ref="actionBar" class="msg-actions" role="group" aria-label="消息操作" :style="actionPosition">
        <el-popover v-if="showReactPicker" ref="reactPickerRef" trigger="click" placement="top" :width="228" popper-class="reaction-popper"
          @show="reactPickerOpen = true" @hide="reactPickerOpen = false">
          <template #reference>
            <button type="button" class="msg-action-btn" aria-label="回应" title="回应" @click.stop>
              <CirclePlus aria-hidden="true" />
            </button>
          </template>
          <ReactionBar @toggle="onReact" />
        </el-popover>
        <button v-for="action in messageActions" :key="action.key || action.label" type="button"
          class="msg-action-btn" :class="{ 'recall-btn': action.label === '撤回', 'is-saved': action.saved }"
          :aria-label="action.label" :title="action.saved ? action.label + '，点击查看' : action.label" :disabled="action.disabled" @click.stop="action.run">
          <component :is="action.icon" aria-hidden="true" />
        </button>
      </div>
      <div class="msg-time">
        {{ formatTime(message.createTime) }}
        <span v-if="isMine && message.status" class="status-icon" :class="message.status.toLowerCase()">
          <span v-if="message.status === 'SENDING'" class="sending-icon">发送中…</span>
          <span v-else-if="message.status === 'SENT'" class="sent-icon">已发送</span>
          <span v-else-if="message.status === 'DELIVERED'" class="delivered-icon">已送达</span>
          <span v-else-if="message.status === 'READ'" class="read-icon">已读</span>
          <button v-else-if="message.status === 'FAILED'" class="failed-icon" @click="useMessageStore().retryMessage(message)">发送失败 · 重试</button>
        </span>
        <button v-if="messageActions.length || showReactPicker" type="button" class="touch-actions" aria-label="消息操作"
          @click.stop="openTouchActions">
          <MoreFilled aria-hidden="true" />
        </button>
      </div>
      <div v-if="!message.recall && (message.edited || (props.stream === 'BROADCAST' && message.readCount != null))" class="stream-meta">
        <span v-if="message.edited" class="edited-tag">已编辑</span>
        <span v-if="props.stream === 'BROADCAST' && message.readCount != null" class="read-count">{{ message.readCount }} 人已读</span>
      </div>
      <el-popover v-if="groupReceipt" placement="top-end" trigger="hover" popper-class="receipt-popover" :width="220">
        <template #reference>
          <button type="button" class="read-receipt">{{ receiptLabel }}</button>
        </template>
        <div v-if="groupReceipt.read.length" class="receipt-section">
          <div class="receipt-title">已读 {{ groupReceipt.read.length }}</div>
          <ul class="receipt-list">
            <li v-for="member in groupReceipt.read" :key="member.userId">{{ member.nickname }}</li>
          </ul>
        </div>
        <div v-if="groupReceipt.unread.length" class="receipt-section">
          <div class="receipt-title">未读 {{ groupReceipt.unread.length }}</div>
          <ul class="receipt-list">
            <li v-for="member in groupReceipt.unread" :key="member.userId">{{ member.nickname }}</li>
          </ul>
        </div>
      </el-popover>
    </div>
  </div>
</template>

<script setup lang="ts">
import { actionId } from '@/api/growth'
import AvatarImage from './AvatarImage.vue'
import AppIcon from './AppIcon.vue'
import UserCard from './UserCard.vue'
import StickerChatMessage from './sticker/StickerChatMessage.vue'
import { useRouter } from 'vue-router'
import { safeHtml } from '@/utils/safeHtml'
import { computed, nextTick, onUnmounted, toRef, ref, watch, type Component, type CSSProperties } from 'vue'
import { ChatLineRound, Star, StarFilled, Finished, SuccessFilled, Promotion, CircleCheck, Bell, RefreshLeft,
  RefreshRight, VideoPause, MoreFilled, EditPen, CirclePlus, Top, Warning } from '@element-plus/icons-vue'
import ReactionBar from './ReactionBar.vue'
import { desktopAvailable, downloadAsset, fileSize, parseMessageMeta, safeHttpLink, startReminder, savedSettingsRoute, type Asset } from '@/utils/desktop'
import { computeActionPosition } from '@/utils/messageActionPosition'
import { splitReceiptMembers } from '@/utils/readReceipts'
import { hasSavedMessage, saveMessage } from '@/utils/personalChatState'
import request from '@/utils/request'
import { formatMessageTime as formatTime } from '@/utils/messageTime'
import { marked } from 'marked'
import { useConversationStore } from '@/stores/conversation'
import { useMessageStore } from '@/stores/message'
import { useUserStore } from '@/stores/user'
import { useGroupStore } from '@/stores/group'
import { useChannelStore } from '@/stores/channel'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { Message } from '@/types'

marked.setOptions({ breaks: true })

const props = withDefaults(defineProps<{ message: Message; isMine: boolean; selection?: boolean; selected?: boolean;
  stream?: 'BROADCAST' | 'DISCUSSION' | null; channelConversationId?: number; canReact?: boolean; canEdit?: boolean; canModerate?: boolean; canReply?: boolean;
  historyOnly?: boolean; canPin?: boolean; canReport?: boolean; canOpenTopic?: boolean }>(), { canReply: true })
const emit = defineEmits<{ reply: [msg: Message]; toggle: []; forward: []; react: [emoji: string]; edit: [content: string];
  pin: []; report: []; topic: []; source: [messageId: number] }>()

const router = useRouter()
const message = toRef(props, 'message')
const conversationStore = useConversationStore()
const messageStore = useMessageStore()
const userStore = useUserStore()
const groupStore = useGroupStore()
const channelStore = useChannelStore()

const messageRow = ref<HTMLElement>()
const messageBody = ref<HTMLElement>()
const messageBubble = ref<HTMLElement>()
const actionBar = ref<HTMLElement>()
const actionPosition = ref<CSSProperties>()
const reactPickerOpen = ref(false)
const isSystemMessage = computed(() => !props.message.recall && String(props.message.contentType || '').toUpperCase() === 'SYSTEM')

function findMessageContainer(el: HTMLElement): HTMLElement | null {
  const matched = el.closest('.messages, .stream-messages, .history-list') as HTMLElement | null
  if (matched) return matched
  let cur = el.parentElement
  while (cur) {
    const overflowY = getComputedStyle(cur).overflowY
    if (overflowY === 'auto' || overflowY === 'scroll') return cur
    cur = cur.parentElement
  }
  return el.parentElement
}

function positionActions() {
  if (isSystemMessage.value) return
  const body = messageBody.value
  const bubble = messageBubble.value
  const bar = actionBar.value
  const list = body ? findMessageContainer(body) : null
  if (!body || !bubble || !bar || !list) return

  const listRect = list.getBoundingClientRect()
  const frameWidth = list.clientWidth || listRect.width
  const frameHeight = list.clientHeight || listRect.height
  if (!frameWidth || !frameHeight) return

  // Measure natural single-row size first
  bar.style.flexWrap = 'nowrap'
  bar.style.maxWidth = 'none'
  const naturalWidth = bar.offsetWidth
  const naturalHeight = bar.offsetHeight
  if (!naturalWidth || !naturalHeight) return

  const row = body.getBoundingClientRect()
  const content = bubble.getBoundingClientRect()
  const result = computeActionPosition({
    frame: {
      left: listRect.left,
      top: listRect.top,
      right: listRect.left + frameWidth,
      bottom: listRect.top + frameHeight
    },
    body: { left: row.left, top: row.top, right: row.right, bottom: row.bottom },
    bubble: { top: content.top, bottom: content.bottom, height: content.height },
    bar: { width: naturalWidth, height: naturalHeight },
    isMine: props.isMine,
    gap: 6,
    measureWrapped: (maxW: number) => {
      bar.style.flexWrap = 'wrap'
      bar.style.maxWidth = `${Math.floor(maxW)}px`
      return { width: bar.offsetWidth, height: bar.offsetHeight }
    }
  })

  const style: CSSProperties = {
    left: `${result.left - row.left}px`,
    top: `${result.top - row.top}px`,
    right: 'auto',
    bottom: 'auto',
    flexWrap: result.wrap ? 'wrap' : 'nowrap',
    maxWidth: result.maxWidth ? `${Math.floor(result.maxWidth)}px` : 'none'
  }
  // Apply synchronously to prevent first-frame overlap before reactive flush
  bar.style.left = style.left as string
  bar.style.top = style.top as string
  bar.style.right = 'auto'
  bar.style.bottom = 'auto'
  bar.style.flexWrap = style.flexWrap as string
  bar.style.maxWidth = style.maxWidth as string
  actionPosition.value = style
}

function onPointerLeave(event: PointerEvent) {
  if (event.pointerType !== 'mouse' || reactPickerOpen.value) return
  const row = messageRow.value
  const active = document.activeElement as HTMLElement | null
  if (row && active && row.contains(active)) active.blur()
}

function openTouchActions(event: MouseEvent) {
  (event.currentTarget as HTMLButtonElement).focus()
  positionActions()
}

const messageMeta = computed(() => parseMessageMeta(props.message.meta))
const managedAttachments = computed<Asset[]>(() => Array.isArray(messageMeta.value.managedAttachments) ? messageMeta.value.managedAttachments : [])
const displayConversation = computed(() => props.channelConversationId || conversationStore.currentConversation?.id || props.message.conversationId)
const forwardedItems = computed<{ sender: string; time: string; text: string; stickerOrdinal?: number; stickerPackId?:number }[]>(() => Array.isArray(messageMeta.value.forwardItems) ? messageMeta.value.forwardItems : [])
const transferable = computed(() => !isSystemMessage.value && !props.message.recall && !['SENDING','FAILED'].includes(props.message.status)
  && !forwardedItems.value.length && (managedAttachments.value.length > 0 || ['TEXT','AI'].includes(props.message.contentType) ||
    props.message.contentType==='STICKER' && Boolean(messageMeta.value.stickerPackId)))
const previewOpen = ref(false)
const previewUrl = ref('')
let previewVersion = 0
function closePreview() { previewVersion++; if (previewUrl.value) URL.revokeObjectURL(previewUrl.value); previewUrl.value = '' }
onUnmounted(closePreview)
async function openAsset(asset: Asset, preview: boolean) {
  const target = displayConversation.value
  if (!target) return
  if (preview) closePreview()
  const version = previewVersion
  try {
    const url = await downloadAsset(target, props.message.id, asset, preview)
    if (url && version === previewVersion) { previewUrl.value = url; previewOpen.value = true }
    else if (url) URL.revokeObjectURL(url)
  } catch { /* 请求层提示 */ }
}
function remind() {
  const target = conversationStore.currentConversation?.id
  if (target) startReminder(target, props.message.id)
}

const regenerating = ref(false)
const showForward = ref(false)
const forwardTarget = ref<number>()
const forwarding = ref(false)
async function regenerate() {
  if(regenerating.value)return
  regenerating.value=true;messageStore.isRobotTyping=true
  try { await request.post(`/robot/regenerate/${conversationStore.currentConversation?.id}`, undefined, { headers: { "Idempotency-Key": actionId() } }) }
  catch { messageStore.isRobotTyping=false }
  finally { regenerating.value=false }
}
async function stopStream() {
  await request.post(`/robot/stream/${message.value.id}/stop`)
}
function saveCurrent(todo: boolean) {
  const id = conversationStore.currentConversation?.id
  if (!id) return
  try {
    const result = saveMessage(props.message, id, todo)
    if (result === 'existing') {
      void router.push(savedSettingsRoute)
    } else if (result === 'saved') {
      ElMessage.success(todo ? '已加入待办，可在「设置 → 收藏待办」查看' : '已收藏，可在「设置 → 收藏待办」查看')
    } else {
      ElMessage.warning('这条消息暂时无法保存')
    }
  } catch {
    ElMessage.error('保存失败，请重试')
  }
}
async function forwardMessage() {
  if (!forwardTarget.value || forwarding.value) return
  forwarding.value = true
  try {
    await request.post('/message/send', {
      conversationId: forwardTarget.value, content: props.message.content,
      contentType: props.message.contentType === 'AI' ? 'TEXT' : props.message.contentType,
      stickerItemId: props.message.contentType==='STICKER' ? messageMeta.value.stickerItemId : undefined,
      meta: JSON.stringify({ forwarded: true, sourceName: props.message.senderName || '消息', clientMsgId: `${Date.now()}-${Math.random()}` })
    })
    showForward.value = false
    ElMessage.success('已转发')
  } finally { forwarding.value = false }
}

const showSenderName = computed(() => !isSystemMessage.value && !props.isMine && props.message.senderName)
const senderName = computed(() => props.message.senderName || '用户')
const myUserId = Number(localStorage.getItem('userId'))
const showReactPicker = computed(() => !isSystemMessage.value && !!props.stream && !!props.canReact && !message.value.recall)
const reactPickerRef = ref<{ hide: () => void }>()

function onReact(emoji: string) {
  reactPickerRef.value?.hide()
  emit('react', emoji)
}

const groupReceipt = computed(() => {
  if (!props.isMine || conversationStore.currentConversation?.type !== 'GROUP') return null
  if (message.value.recall) return null
  const messageId = Number(message.value.id)
  if (!Number.isFinite(messageId)) return null
  const split = splitReceiptMembers(messageStore.readReceiptMembers, messageId, Number(props.message.senderId))
  if (!split.read.length && !split.unread.length) return null
  return split
})
const receiptLabel = computed(() => {
  const split = groupReceipt.value
  if (!split) return ''
  return split.read.length ? `${split.read.length}人已读` : `${split.unread.length}人未读`
})
const creditRequired = computed(() => props.message.contentType === 'AI' && messageMeta.value?.aiErrorReason === 'AI_CREDIT_INSUFFICIENT')
const isAiMessage = computed(() => props.message.contentType === 'AI')

const isForwarded = computed(() => {
  try { return JSON.parse(props.message.meta || '{}').forwarded === true } catch { return false }
})

const isAtAll = computed(() => {
  if (!props.message.meta) return false
  try {
    const meta = typeof props.message.meta === 'string' ? JSON.parse(props.message.meta) : props.message.meta
    return !!meta.atAll
  } catch {
    return props.message.meta.includes('atAll')
  }
})

const isMentionedMe = computed(() => {
  if (props.isMine) return false
  if (isAtAll.value) return true
  if (!props.message.meta) return false
  try {
    const meta = typeof props.message.meta === 'string' ? JSON.parse(props.message.meta) : props.message.meta
    const currentUserId = Number(localStorage.getItem('userId'))
    return Array.isArray(meta.atUserIds) && meta.atUserIds.includes(currentUserId)
  } catch { return false }
})

// 解析消息内容为内容块数组
interface ContentBlock { type: 'text' | 'image'; content?: string; url?: string }
const contentBlocks = computed<ContentBlock[]>(() => {
  const c = props.message.content
  if (!c) return []
  // 尝试解析为 JSON 混合内容
  if (c.startsWith('[')) {
    try {
      const arr = JSON.parse(c)
      return arr.map((item: any) => ({
        type: item.type || 'text',
        content: item.content,
        url: item.url
      }))
    } catch { /* fall through */ }
  }
  return []
})

// 检查是否单个图片块
const isSingleImageBlock = computed(() => {
  return contentBlocks.value.length === 1 && contentBlocks.value[0].type === 'image'
})

const canRecall = computed(() => {
  if (message.value.recall) return false
  if (props.stream === 'BROADCAST') return props.canModerate === true
  
  // 自己发送的，2分钟内可撤回
  if (props.isMine) {
    const createTime = new Date(message.value.createTime).getTime()
    const now = new Date().getTime()
    return (now - createTime) < 2 * 60 * 1000
  }

  // 群主或管理员可撤回任何人消息
  const conv = conversationStore.conversations.find(c => c.id === message.value.conversationId)
  if (conv?.type === 'GROUP') {
    const currentMember = groupStore.members.find(m => m.userId === userStore.currentUser?.id)
    return currentMember?.role === 'OWNER' || currentMember?.role === 'ADMIN'
  }

  // 频道广播/讨论流：频道主或管理员可撤回他人消息（不限 2 分钟）
  if (props.stream) return props.canModerate === true

  return false
})

interface MessageAction {
  key?: string
  saved?: boolean
  label: string
  icon: Component
  run: () => void
  disabled?: boolean
}

const messageActions = computed<MessageAction[]>(() => {
  if (isSystemMessage.value) return []
  const current = message.value
  const actions: MessageAction[] = []
  if (props.canReport && !current.recall && !['SENDING', 'FAILED'].includes(current.status)) {
    actions.push({ label: '举报消息', icon: Warning, run: () => emit('report') })
  }
  if (props.canOpenTopic && !current.recall && !['SENDING', 'FAILED'].includes(current.status)) {
    if (props.stream === 'BROADCAST') actions.push({ label: '查看相关讨论', icon: ChatLineRound, run: () => emit('topic') })
    const topic = current.broadcastTopicId
    if (topic) actions.push({ label: '查看原广播', icon: ChatLineRound, run: () => emit('source', topic) })
  }
  if (props.historyOnly) return actions
  // 频道广播流为单向发布，不提供回复入口
  if (!current.recall && props.stream !== 'BROADCAST' && props.canReply) {
    actions.push({ label: '回复', icon: ChatLineRound, run: () => emit('reply', current) })
  }
  if (!current.recall && !['SENDING', 'FAILED'].includes(current.status)) {
    if (props.canPin) actions.push({ label: '置顶广播', icon: Top, run: () => emit('pin') })
    const conversationId = conversationStore.currentConversation?.id
    const favorite = conversationId !== undefined && hasSavedMessage(conversationId, current.id)
    const todo = conversationId !== undefined && hasSavedMessage(conversationId, current.id, true)
    actions.push(
      { key: 'favorite', label: favorite ? '已收藏' : '收藏', icon: favorite ? StarFilled : Star, saved: favorite, run: () => saveCurrent(false) },
      { key: 'todo', label: todo ? '已加入待办' : '待办', icon: todo ? SuccessFilled : Finished, saved: todo, run: () => saveCurrent(true) }
    )
    if (desktopAvailable.value) {
      if (transferable.value) {
        actions.push({ label: '转发', icon: Promotion, run: () => emit('forward') })
        if (!props.selection) actions.push({ label: '多选', icon: CircleCheck, run: () => emit('toggle') })
      }
      actions.push({ label: '设提醒', icon: Bell, run: remind })
    } else if (current.contentType!=='STICKER' || transferable.value) {
      actions.push({ label: '转发', icon: Promotion, run: () => { showForward.value = true } })
    }
  }
  if (current.contentType === 'AI' && current.status !== 'SENDING' && conversationStore.currentConversation?.type === 'SINGLE') {
    actions.push({ label: '重新生成', icon: RefreshRight, run: regenerate, disabled: regenerating.value })
  }
  if (current.contentType === 'AI' && current.status === 'SENDING') {
    actions.push({ label: '停止生成', icon: VideoPause, run: stopStream })
  }
  if (props.stream === 'BROADCAST' && props.canEdit && current.contentType === 'TEXT'
    && !current.recall && !['SENDING', 'FAILED'].includes(current.status)) {
    actions.push({ label: '编辑', icon: EditPen, run: () => emit('edit', current.content) })
  }
  if (canRecall.value) actions.push({ label: '撤回', icon: RefreshLeft, run: handleRecall })
  return actions
})

watch(() => [messageActions.value.length, showReactPicker.value], () => {
  if (messageBubble.value?.matches(':hover') || messageRow.value?.matches(':focus-within')) {
    void nextTick(positionActions)
  }
})

async function handleRecall() {
  try {
    await ElMessageBox.confirm('确定要撤回这条消息吗？', '提示', { type: 'warning' })
    await messageStore.recallMessage(message.value.id)
    ElMessage.success('消息已撤回')
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e?.message || '撤回失败')
  }
}

function renderMarkdown(text: string): string {
  if (!text) return ''
  try {
    let html = marked.parse(text) as string
    
    // 高亮 @ 提及
    html = html.replace(/@([^\s@<>]+)/g, '<span class="mention-tag">@$1</span>')

    const parser = new DOMParser()
    const doc = parser.parseFromString(html, 'text/html')
    const preBlocks = doc.querySelectorAll('pre')
    
    preBlocks.forEach(pre => {
      const code = pre.querySelector('code')
      if (code) {
        if ((window as any).hljs) {
          (window as any).hljs.highlightElement(code)
        }
        pre.style.position = 'relative'
        const btn = doc.createElement('button')
        btn.className = 'copy-code-btn'
        btn.setAttribute('data-code', code.innerText)
        btn.innerHTML = '复制'
        pre.appendChild(btn)
      }
    })
    return doc.body.innerHTML
  } catch {
    return text
  }
}

function handleContentClick(e: MouseEvent) {
  const target = e.target as HTMLElement
  if (target.classList.contains('copy-code-btn')) {
    const code = target.getAttribute('data-code')
    if (code) {
      navigator.clipboard.writeText(code)
      const oldText = target.innerHTML
      target.innerHTML = '已复制'
      target.classList.add('copied')
      setTimeout(() => {
        target.innerHTML = oldText
        target.classList.remove('copied')
      }, 2000)
    }
  }
}

function getImageUrlFromJson(jsonStr: string): string {
  try {
    const arr = JSON.parse(jsonStr)
    if (Array.isArray(arr) && arr[0]?.url) {
      return arr[0].url
    }
  } catch { /* ignore */ }
  return jsonStr
}

const senderAvatar = computed(() => {
  if (props.isMine) return userStore.currentUser?.avatar
  const senderId = props.message.senderId
  if (inCurrentChannel.value) {
    return channelStore.members.find(member => member.userId === senderId)?.avatar
  }
  const conversation = conversationStore.currentConversation
  if (conversation?.type === 'SINGLE' && conversation.targetUser?.id === senderId) {
    return conversation.targetUser.avatar
  }
  if (inCurrentGroup.value) {
    return groupStore.members.find(member => member.userId === senderId)?.user?.avatar
  }
  return undefined
})

const canOpenUserCard = computed(() => !props.isMine && !!props.message.senderId)
// 已在该用户的单聊里时资料卡不再提供「发私信」入口
const hideChatInSingle = computed(() => conversationStore.currentConversation?.type === 'SINGLE')

// 历史消息可能持久化在发送者本人的会话行下（消息行 conversationId 不等于正在查看的会话），
// 成员表兜底以「正在查看的会话/频道」为键，不依赖消息行 conversationId
const inCurrentChannel = computed(() => {
  if (!props.stream) return false
  const viewingConvId = props.channelConversationId ?? conversationStore.currentConversation?.id
  return viewingConvId != null && channelStore.currentChannel?.conversationId === viewingConvId
})
const inCurrentGroup = computed(() => {
  const conversation = conversationStore.currentConversation
  return conversation?.type === 'GROUP' && groupStore.membersGroupId === conversation.typeId
})

// 历史消息不带 senderName，资料卡名字按成员表兜底，保证能看出要私聊的是谁
const cardUserName = computed(() => {
  if (props.message.senderName) return props.message.senderName
  const senderId = props.message.senderId
  if (inCurrentChannel.value) {
    const member = channelStore.members.find(m => m.userId === senderId)
    return member?.nickname || member?.username || '用户'
  }
  const conversation = conversationStore.currentConversation
  if (conversation?.type === 'SINGLE' && conversation.targetUser?.id === senderId) {
    return conversation.targetUser.nickname || conversation.targetUser.username || '用户'
  }
  if (inCurrentGroup.value) {
    const user = groupStore.members.find(m => m.userId === senderId)?.user
    if (user?.nickname || user?.username) return user.nickname || user.username
  }
  return '用户'
})

const senderIsRobot = computed(() => {
  if (isAiMessage.value) return true
  const senderId = props.message.senderId
  if (inCurrentChannel.value) {
    return channelStore.members.find(member => member.userId === senderId)?.userRole === 'ROBOT'
  }
  if (inCurrentGroup.value) {
    return groupStore.members.find(member => member.userId === senderId)?.user?.role === 'ROBOT'
  }
  return false
})

const avatarText = computed(() => {
  if (props.isMine) return '我'
  if (isAtAll.value) return '@'
  return senderName.value[0] || '?'
})

const avatarStyle = computed(() => {
  if (props.isMine) {
    return { background: 'var(--primary)', color: 'white' }
  }
  if (isAiMessage.value) {
    return { background: '#EEF2FF' }
  }
  const colors = ['#DBEAFE', '#D1FAE5', '#FCE7F3', '#FEF3C7', '#FEE2E2', '#F3E8FF']
  const textColors: Record<string, string> = { '#DBEAFE': '#2563EB', '#D1FAE5': '#059669', '#FCE7F3': '#DB2777', '#FEF3C7': '#D97706', '#FEE2E2': '#DC2626', '#F3E8FF': '#7C3AED' }
  const idx = (senderName.value.charCodeAt(0) || 0) % colors.length
  return { background: colors[idx], color: textColors[colors[idx]] }
})

</script>

<style scoped>
.broadcast-code { max-width: 100%; overflow: auto; margin: 0; white-space: pre; }
.credit-link { display: inline-block; padding: 3px 0; color: var(--primary); font-size: 13px; }
.message-selection { align-self:flex-start; margin-top:9px; accent-color:var(--primary) }
.managed-asset { display:flex; align-items:center; gap:7px; flex-wrap:wrap; padding:5px 0; overflow-wrap:anywhere }
.managed-preview { display:block; max-width:100%; max-height:65vh; margin:auto }
.merged-forward summary { cursor:pointer; font-weight:600 }
.merged-forward article { margin-top:7px; padding-top:7px; border-top:1px solid var(--border) }
.merged-forward p { white-space:pre-wrap; overflow-wrap:anywhere }

.message-row {
  display: flex;
  gap: 8px;
  max-width: 72%;
  animation: msgIn 0.2s ease-out;
}
@keyframes msgIn {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 1; transform: translateY(0); }
}
.message-row.outgoing {
  align-self: flex-end;
  flex-direction: row-reverse;
}
.message-row.incoming {
  align-self: flex-start;
}
.message-row.system {
  align-self: center;
  justify-content: center;
  width: 100%;
  max-width: 100%;
  gap: 0;
  margin: 2px 0;
}
.message-row:not(.system):hover,
.message-row:not(.system):focus-within {
  position: relative;
  z-index: 8;
}
.system-notice {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 6px;
  max-width: min(88%, 560px);
  padding: 5px 12px;
  border-radius: 999px;
  background: #F0FDFA;
  border: 1px solid #99F6E4;
  color: #134E4A;
  font-size: 12px;
  line-height: 1.45;
  text-align: center;
  word-break: break-word;
}
.system-badge {
  flex-shrink: 0;
  padding: 1px 6px;
  border-radius: 999px;
  background: #0F766E;
  color: #FFFFFF;
  font-size: 10px;
  font-weight: 600;
  line-height: 1.4;
  letter-spacing: 0.02em;
}
.system-content {
  color: #134E4A;
  font-weight: 500;
}
.system-time {
  flex-shrink: 0;
  color: #0F766E;
  opacity: 0.78;
  font-size: 11px;
}
.msg-avatar {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  font-weight: 600;
  flex-shrink: 0;
  align-self: flex-start;
}
.msg-body {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}
.message-row.mention .msg-bubble .text-msg {
  background: #FFFBEB !important;
  border: 1px solid #FEF3C7;
  color: var(--text-primary); /* 强制覆盖文字颜色，防止 outgoing 时为白色不可读 */
}
.text-msg :deep(.mention-tag) {
  color: var(--primary);
  font-weight: 600;
  background: rgba(79, 70, 229, 0.1);
  padding: 0 4px;
  border-radius: 4px;
}
.message-row.outgoing:not(.mention) .text-msg :deep(.mention-tag) {
  color: white;
  background: rgba(255, 255, 255, 0.2);
}

.msg-sender {
  font-size: 11px;
  color: var(--text-secondary);
  font-weight: 500;
  margin-bottom: 2px;
  margin-left: 4px;
  display: flex;
  align-items: center;
}
.ai-badge {
  font-size: 10px;
  background: var(--primary);
  color: white;
  padding: 1px 5px;
  border-radius: 4px;
  margin-right: 4px;
  font-weight: 600;
}
.at-all-badge {
  font-size: 10px; background: #EF4444; color: white; padding: 1px 5px;
  border-radius: 4px; margin-right: 4px; font-weight: 600;
}
.reply-quote {
  font-size: 11px; color: var(--text-secondary); padding: 4px 8px;
  background: var(--surface-3); border-left: 2px solid var(--primary);
  border-radius: 0 4px 4px 0; margin-bottom: 4px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.reply-arrow { color: var(--primary); margin-right: 4px; }
.msg-actions {
  position: absolute;
  top: auto;
  bottom: calc(100% + 6px);
  left: 0;
  right: auto;
  z-index: 6;
  display: flex;
  align-items: center;
  width: max-content;
  flex-wrap: nowrap;
  gap: 1px;
  padding: 2px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--surface-1);
  box-shadow: 0 4px 14px rgba(31, 41, 55, 0.12);
  visibility: hidden;
  pointer-events: none;
}
.message-row.outgoing .msg-actions {
  left: auto;
  right: 0;
}
.msg-actions::before {
  content: '';
  position: absolute;
  inset: -6px;
  z-index: -1;
}
.message-row:focus-within .msg-actions {
  visibility: visible;
  pointer-events: auto;
}
@media (hover: hover) {
  /* 仅悬浮气泡显示操作条；移入操作条靠自身 hover 与 ::before -6px 热区保持不消失 */
  .msg-bubble:hover ~ .msg-actions,
  .msg-actions:hover {
    visibility: visible;
    pointer-events: auto;
  }
}
.msg-action-btn,
.touch-actions {
  display: grid;
  place-items: center;
  flex: none;
  width: 27px;
  height: 27px;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
}
.msg-action-btn svg,
.touch-actions svg {
  width: 16px;
  height: 16px;
}
.msg-action-btn.is-saved,
.msg-action-btn:hover,
.msg-action-btn:focus-visible,
.touch-actions:hover,
.touch-actions:focus-visible {
  background: #eef2ff;
  color: var(--primary);
}
.msg-action-btn:focus-visible,
.touch-actions:focus-visible {
  outline: 2px solid var(--primary);
  outline-offset: -2px;
}
.msg-action-btn.recall-btn:hover,
.msg-action-btn.recall-btn:focus-visible {
  background: #fef2f2;
  color: #b91c1c;
}
.msg-action-btn:disabled {
  opacity: 0.45;
  cursor: default;
}
.touch-actions {
  display: none;
  width: 24px;
  height: 24px;
}
@media (hover: none) {
  .touch-actions { display: grid; }
}
@media (max-width: 400px) {
  .msg-action-btn { width: 23px; }
}
.msg-body { position: relative; }
.msg-bubble {
  padding: 8px 12px;
  border-radius: 16px;
  font-size: 13px;
  line-height: 1.5;
  word-break: break-word;
  max-width: 100%;
}
.message-row.incoming .msg-bubble {
  background: #F3F4F6;
  color: var(--text-primary);
  border-bottom-left-radius: 4px;
}
.message-row.outgoing .msg-bubble {
  background: var(--primary);
  color: white;
  border-bottom-right-radius: 4px;
}
.message-row.ai .msg-bubble {
  background: linear-gradient(135deg, #EEF2FF, #f5f3ff);
  border: 1px solid #c7d2fe;
  color: var(--primary);
}
.msg-image {
  max-width: 200px;
  max-height: 200px;
  border-radius: 8px;
  cursor: pointer;
  display: block;
}
.image-placeholder {
  width: 120px;
  height: 120px;
  background: linear-gradient(135deg, #f0f0f0 0%, #e0e0e0 100%);
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.loading-spinner {
  width: 24px;
  height: 24px;
  border: 3px solid #d0d0d0;
  border-top-color: var(--primary);
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}
@keyframes spin {
  to { transform: rotate(360deg); }
}
.image-error {
  width: 120px;
  height: 120px;
  background: #f5f5f5;
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #999;
  font-size: 12px;
}
.file-msg {
  background: var(--surface-2);
  padding: 8px 12px;
  border-radius: 8px;
  font-size: 13px;
  color: var(--primary);
}
.recalled { color: var(--text-secondary); font-size: 13px; font-style: italic; padding: 4px 8px; }
.msg-time {
  font-size: 10px;
  color: var(--text-muted);
  margin-top: 2px;
  margin-left: 4px;
  display: flex;
  align-items: center;
  gap: 4px;
}
.message-row.outgoing .msg-time { text-align: right; justify-content: flex-end; }
.status-icon { font-size: 11px; user-select: none; }
.reaction-row { display: flex; flex-wrap: wrap; gap: 4px; margin-top: 4px; }
.reaction-chip {
  display: inline-flex; align-items: center; gap: 3px;
  border: 1px solid var(--border); background: var(--surface-2);
  border-radius: 12px; padding: 1px 8px; font-size: 12px; line-height: 18px;
  cursor: pointer; transition: all 0.15s;
}
.reaction-chip:hover { border-color: var(--primary); }
.reaction-chip.mine { background: #EEF2FF; border-color: var(--primary); }
.reaction-count { font-size: 11px; color: var(--text-secondary); }
.stream-meta { display: flex; gap: 8px; margin-top: 2px; margin-left: 4px; font-size: 10px; color: var(--text-muted); }
.message-row.outgoing .stream-meta { justify-content: flex-end; }
.read-count { color: var(--text-secondary); }
.read-receipt {
  align-self: flex-start;
  margin-top: 2px;
  padding: 0;
  border: 0;
  background: none;
  font-size: 11px;
  color: var(--text-muted);
  cursor: default;
}
.message-row.outgoing .read-receipt { align-self: flex-end; color: var(--text-secondary); }
.receipt-section { text-align: left; }
.receipt-section + .receipt-section { margin-top: 8px; border-top: 1px solid var(--border); padding-top: 6px; }
.receipt-title { font-weight: 600; font-size: 12px; color: #374151; }
.receipt-list { list-style: none; margin: 4px 0 0; padding: 0; max-height: 150px; overflow-y: auto; }
.receipt-list li { font-size: 12px; color: #4B5563; padding: 2px 0; }
.sent-icon { color: var(--text-muted); }
.delivered-icon { color: var(--text-secondary); }
.read-icon { color: #3B82F6; }
.failed-icon { color: #EF4444; }
.content-block { margin-bottom: 4px; }
.content-block:last-child { margin-bottom: 0; }
.content-block .text-msg { line-height: 1.5; }
/* Markdown 样式 */
.text-msg :deep(a) { color: inherit; text-decoration: underline; }
.text-msg :deep(code) { background: rgba(0,0,0,0.08); padding: 2px 4px; border-radius: 4px; font-size: 12px; font-family: 'Fira Code', monospace; }
.text-msg :deep(pre) { background: #1E1E1E; color: #D4D4D4; padding: 12px; border-radius: 8px; overflow-x: auto; margin: 8px 0; position: relative; }
.text-msg :deep(pre code) { background: none; padding: 0; font-size: 12px; line-height: 1.6; }
.text-msg :deep(.copy-code-btn) {
  position: absolute; top: 8px; right: 8px; padding: 2px 8px; font-size: 10px;
  background: rgba(255,255,255,0.1); border: 1px solid rgba(255,255,255,0.2);
  color: #A9A9A9; border-radius: 4px; cursor: pointer; transition: all 0.2s;
}
.text-msg :deep(.copy-code-btn:hover) { background: rgba(255,255,255,0.2); color: white; }
.text-msg :deep(.copy-code-btn.copied) { background: #10B981; color: white; border-color: #10B981; }
.text-msg :deep(strong) { font-weight: 600; }
.text-msg :deep(p) { margin: 0 0 4px 0; }
.text-msg :deep(p:last-child) { margin-bottom: 0; }
.text-msg :deep(ul), .text-msg :deep(ol) { 
  margin: 4px 0; 
  padding-left: 20px; 
  list-style-position: outside;
}
.text-msg :deep(li) { margin-bottom: 2px; }
.text-msg :deep(li:last-child) { margin-bottom: 0; }

.message-row.sticker-row .msg-bubble {
  background:transparent; border:0; box-shadow:none; padding:3px 1px;
  color:var(--text-primary,#1f2937);
}
</style>

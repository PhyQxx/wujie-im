export interface User {
  id: number
  username: string
  ssoId?: string
  phone?: string
  email?: string
  accountSetupRequired?: boolean
  role?: string
  status: number
  userStatus: 'ONLINE' | 'OFFLINE' | 'AWAY' | 'DND'
  lastActiveTime?: string
  avatar?: string
  nickname?: string
  signature?: string
}

export interface Message {
  id: number
  conversationId: number
  senderId: number
  senderName?: string
  content: string
  contentType: 'TEXT' | 'IMAGE' | 'FILE' | 'SYSTEM' | 'CODE' | 'AI' | 'MIXED' | 'STICKER'
  meta?: any
  status: 'SENDING' | 'SENT' | 'DELIVERED' | 'READ' | 'RECALLED' | 'FAILED'
  recall?: boolean
  replyId?: number
  broadcastTopicId?: number
  replyContent?: string
  createTime: string
  stream?: MessageStream
  reactions?: ReactionAgg[]
  readCount?: number
  edited?: number
  editedAt?: string
}

export type MessageStream = 'DEFAULT' | 'BROADCAST' | 'DISCUSSION'

export interface ReactionAgg {
  emoji: string
  count: number
  userIds: number[]
}

export type ChannelRole = 'OWNER' | 'ADMIN' | 'MEMBER'

export interface ChannelSummary {
  id: number
  name: string
  description?: string
  avatar?: string
  type: 'PUBLIC' | 'PRIVATE'
  category?: string
  pinned?: boolean
  muted?: boolean
  pinnedMessageId?: number | null
  needAudit?: number
  announcement?: string
  ownerId: number
  inviteCode?: string
  conversationId?: number
  role: ChannelRole
  memberCount: number
  unreadCount: number
  discussionUnread: number
  status?: 'ACTIVE' | 'SUSPENDED' | 'DISSOLVED'
  moderationVersion?: string
}

export interface ChannelMember {
  id: number
  userId: number
  role: ChannelRole
  /** /channel/{id}/members 装配的用户信息（User 实体补充字段） */
  userRole?: string
  username?: string
  nickname?: string
  avatar?: string
  muted?: number
  mutedUntil?: string
  joinTime?: string
  user?: User
}

export type ConversationVisibility = 'OPEN' | 'CLOSED' | 'DELETED'

export interface Conversation {
  id: number
  type: 'SINGLE' | 'GROUP' | 'SELF' | 'CHANNEL'
  typeId: number
  userId: number
  lastMessageId: number
  lastMessageContent?: string
  lastMessageTime?: string
  unreadCount: number
  visibility?: ConversationVisibility
  historyClearedThrough?: number
  firstUnreadId?: number
  targetUser?: User
  groupInfo?: GroupInfo
}

export interface GroupInfo {
  id: number
  name: string
  avatar?: string
  announcement?: string
  type: 'PUBLIC' | 'PRIVATE'
  ownerId: number
  ownerName?: string
  needAudit: boolean
  memberCount?: number
  muteAll?: number
}

export interface GroupMember {
  id: number
  groupId: number
  userId: number
  role: 'OWNER' | 'ADMIN' | 'MEMBER'
  muted: number
  mutedUntil?: string
  joinTime: string
  user?: User
}

export interface FriendRequest {
  id: number
  fromUserId: number
  toUserId: number
  reason?: string
  status: 'PENDING' | 'AGREED' | 'REJECTED'
  createTime: string
  fromUser?: User | null
}

export interface Robot {
  id: number
  name: string
  avatar?: string
  description?: string
  type: 'AI' | 'CUSTOM'
  ownerId: number
  ownerName?: string
  virtualUserId?: number
  aiConfigId?: number
  status: 'ACTIVE' | 'INACTIVE'
  responseMode: string
  contextSize: number
  aiConfig?: AiConfig
}

export interface AiConfig {
  id: number
  name?: string
  provider: 'MINIMAX' | 'GLM' | 'DEEPSEEK' | 'CUSTOM'
  model: string
  apiKey: string
  apiUrl?: string
  systemPrompt?: string
  temperature: number
  maxTokens: number
}

export interface RobotRule {
  id: number
  robotId: number
  ruleType: 'KEYWORD' | 'REGEX' | 'WEBHOOK'
  keyword?: string
  pattern?: string
  webhookUrl?: string
  replyContent?: string
  replyType: string
  priority: number
  enabled: boolean
}

export interface Notification {
  id: number
  userId: number
  type: string
  title?: string
  content?: string
  sourceId?: number
  isRead: boolean
  createTime: string
}

export interface Announcement {
  id: number
  title: string
  content: string
  type: string
  status: number
  publisherId?: number
  publishTime?: string
  isRead?: boolean
  createTime: string
}

export interface WsMessage {
  type: string
  data: any
}

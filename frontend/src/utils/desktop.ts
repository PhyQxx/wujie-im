import { ref } from 'vue'
import request from '@/utils/request'
import type { Conversation } from '@/types'
import type { Router } from 'vue-router'

export const desktopAvailable = ref(false)
export const panels = ref<'search' | 'mentions' | 'reminders' | null>(null)
export const savedSettingsRoute = { name: 'Settings', query: { section: 'saved' } }
export const searchScope = ref<number>()
export const reminderSource = ref<{ conversationId: string; messageId: string }>()
export const desktopId = () => crypto.randomUUID?.() || Array.from(crypto.getRandomValues(new Uint32Array(5))).map(n => n.toString(16)).join('-')

export interface SearchRow {
  id: string
  conversationId: string | null
  messageId: string | null
  title: string
  sender: string | null
  kind: string
  preview: string | null
  time: string | null
  attachmentId: string | null
  url: string | null
  size: number | null
  channelId?: string | null
  stream?: 'DEFAULT' | 'BROADCAST' | 'DISCUSSION' | null
}
export interface Asset { id: string; kind: string; name: string; size: number }

export function conversationTitle(c?: Conversation | null) {
  if (c?.type === 'SELF') return '传给自己'
  return c?.groupInfo?.name || c?.targetUser?.nickname || c?.targetUser?.username || '聊天'
}

export function parseMessageMeta(value: unknown) {
  try {
    const result = typeof value === 'string' ? JSON.parse(value) : value
    return result && typeof result === 'object' && !Array.isArray(result) ? result : {}
  } catch { return {} }
}

export function openDesktopSearch(scope?: number) {
  searchScope.value = scope
  panels.value = 'search'
}

export function startReminder(conversationId: number, messageId: number) {
  reminderSource.value = { conversationId: String(conversationId), messageId: String(messageId) }
  panels.value = 'reminders'
}

export function navigateMessage(router: Router, conversationId: string | number, messageId?: string | number) {
  return router.push({ path: '/conversation', query: { conversation: String(conversationId), ...(messageId ? { message: String(messageId) } : {}) } })
}

export function safeHttpLink(value?: string | null) {
  try {
    const url = new URL(value || '')
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password ? url.href : undefined
  } catch { return undefined }
}

export function fileSize(value?: number | null) {
  if (!value) return ''
  return value >= 1048576 ? (value / 1048576).toFixed(1) + ' MB' : value >= 1024 ? (value / 1024).toFixed(1) + ' KB' : value + ' B'
}

export async function downloadAsset(conversation: string | number, message: string | number, asset: Asset, preview = false) {
  const response = await request.get('/desktop/attachments/' + [conversation, message, asset.id].map(String).join('/'),
    { responseType: 'blob', params: { preview }, timeout: 60000, accountId: localStorage.getItem('userId') || undefined })
  const url = URL.createObjectURL(response as unknown as Blob)
  if (preview) return url
  const link = document.createElement('a')
  link.href = url
  link.download = asset.name
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

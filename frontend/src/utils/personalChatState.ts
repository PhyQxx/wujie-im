import { computed, reactive, ref } from 'vue'
import type { Message } from '@/types'
import request from '@/utils/request'

export const MAX_DRAFT_LENGTH = 32000
interface Preference { pinned?: boolean; muted?: boolean; draft?: string }
export interface SavedMessage {
  key: string
  message: Pick<Message, 'id' | 'content' | 'createTime'>
  conversationId: number
  todo: boolean
  done: boolean
}
interface Snapshot { preferences: Record<number, Preference>; saved: SavedMessage[] }
interface Change {
  id?: string
  operation: 'PREFERENCE' | 'SAVE' | 'DONE' | 'REMOVE'
  conversationId: number
  preferences?: Preference
  messageId?: number
  todo?: boolean
  done?: boolean
  initial?: boolean
  preview?: SavedMessage['message']
}
interface LocalState extends Snapshot { pending: Change[]; deletedHistory?: Record<number, number> }

const accounts = reactive<Record<string, LocalState>>({})
const unavailable = reactive<Record<string, boolean>>({})
const flights = new Map<string, Promise<void>>()
const sending = new Map<string, Set<string | undefined>>()
const timers = new Map<string, number>()
const displayAccount = ref('')
let changeSequence = 0

function currentAccount() { return localStorage.getItem('userId') || '' }
function storageKey(account: string) { return `im:chat-state:${account}` }
const empty = (): LocalState => ({ preferences: {}, saved: [], pending: [] })

function readJson<T>(key: string, fallback: T): T {
  try { return JSON.parse(localStorage.getItem(key) || 'null') ?? fallback }
  catch { return fallback }
}

function withId(change: Change): Change {
  return { ...change, id: globalThis.crypto?.randomUUID?.() || `${Date.now()}-${Math.random()}-${++changeSequence}` }
}

function readLegacy(account: string): LocalState {
  const state = empty()
  const prefix = `im:conversation:${account}:`
  for (let index = 0; index < localStorage.length; index++) {
    const key = localStorage.key(index)
    if (!key?.startsWith(prefix)) continue
    const id = Number(key.slice(prefix.length))
    if (!Number.isSafeInteger(id) || id <= 0) continue
    const preference = readJson<Preference>(key, {})
    if (typeof preference.draft === 'string') preference.draft = preference.draft.slice(0, MAX_DRAFT_LENGTH)
    state.preferences[id] = preference
    if (Object.keys(preference).length) {
      state.pending.push(withId({ operation: 'PREFERENCE', conversationId: id, preferences: preference, initial: true }))
    }
  }
  const saved = readJson<SavedMessage[]>(`im:saved:${account}`, [])
  if (Array.isArray(saved)) {
    for (const item of saved) {
      if (!item || !Number.isSafeInteger(item.conversationId) || !Number.isSafeInteger(item.message?.id)) continue
      const { id, content, createTime } = item.message
      const preview = { id, content: content?.slice(0, 1000), createTime }
      state.saved.push({ ...item, message: preview })
      state.pending.push(withId({ operation: 'SAVE', conversationId: item.conversationId, messageId: id,
        todo: item.todo, done: item.done, preview, initial: true }))
    }
  }
  return state
}

function stateFor(account: string) {
  if (!accounts[account]) {
    accounts[account] = readJson<LocalState | null>(storageKey(account), null) || readLegacy(account)
  }
  return accounts[account]
}

function persist(account: string) {
  try { localStorage.setItem(storageKey(account), JSON.stringify(stateFor(account))) }
  catch { /* Keep the in-memory queue until synchronization is available. */ }
}

function apply(snapshot: Snapshot, change: Change) {
  if (change.operation === 'PREFERENCE') {
    snapshot.preferences[change.conversationId] = { ...snapshot.preferences[change.conversationId], ...change.preferences }
    return
  }
  const key = `${change.conversationId}:${change.messageId}:${!!change.todo}`
  const item = snapshot.saved.find(saved => saved.key === key)
  if (change.operation === 'SAVE' && change.preview && !item) {
    snapshot.saved.unshift({ key, message: change.preview, conversationId: change.conversationId,
      todo: !!change.todo, done: !!change.done })
  } else if (change.operation === 'DONE' && item) {
    item.done = !!change.done
  } else if (change.operation === 'REMOVE' && item) {
    snapshot.saved = snapshot.saved.filter(saved => saved.key !== key)
  }
}

function schedule(account: string, delay = 500) {
  window.clearTimeout(timers.get(account))
  timers.set(account, window.setTimeout(() => {
    timers.delete(account)
    if (currentAccount() === account) void syncPersonalChatState()
  }, delay))
}

export function updatePersonalChatAccount() { displayAccount.value = currentAccount() }

function enqueue(change: Change) {
  const account = currentAccount()
  if (!account) return
  const state = stateFor(account)
  if (change.operation === 'PREFERENCE' && change.preferences?.draft !== undefined) {
    const last = state.pending[state.pending.length - 1]
    if (last?.operation === 'PREFERENCE' && last.preferences?.draft !== undefined && !last.initial &&
        last.conversationId === change.conversationId && !sending.get(account)?.has(last.id)) state.pending.pop()
  }
  state.pending.push(withId(change))
  apply(state, change)
  persist(account)
  if (localStorage.getItem('accessToken')) schedule(account)
}

export function syncPersonalChatState() {
  updatePersonalChatAccount()
  const account = currentAccount()
  if (!account || !localStorage.getItem('accessToken')) return Promise.resolve()
  const active = flights.get(account)
  if (active) return active
  const state = stateFor(account)
  persist(account)
  const batch = state.pending.slice(0, 50)
  const sent = new Set(batch.map(change => change.id))
  sending.set(account, sent)
  const sync = (async () => {
    try {
      const response = await request.post('/conversation/personal-state/sync', {
        changes: batch.map(({ preview, ...change }) => change)
      }, { silent: true, accountId: account })
      if (currentAccount() !== account) return
      const snapshot: Snapshot = response.data
      if (!snapshot?.preferences || !Array.isArray(snapshot.saved)) throw new Error('Invalid chat state response')
      snapshot.saved = snapshot.saved.filter(item => Number(item.message.id) > (state.deletedHistory?.[item.conversationId] || 0))
      const pending = state.pending.filter(change => !sent.has(change.id))
      for (const change of pending) apply(snapshot, change)
      accounts[account] = { ...snapshot, pending, deletedHistory: state.deletedHistory }
      unavailable[account] = false
      persist(account)
      if (pending.length) schedule(account, 0)
    } catch {
      unavailable[account] = true
    } finally {
      flights.delete(account)
      sending.delete(account)
    }
  })()
  flights.set(account, sync)
  return sync
}

export const chatStateWaitingForSync = computed(() => !!unavailable[displayAccount.value] && !!stateFor(displayAccount.value).pending.length)
export function conversationPreference(id: number): Preference { return stateFor(currentAccount()).preferences[id] || {} }
export function saveConversationPreference(id: number, preferences: Preference) {
  enqueue({ operation: 'PREFERENCE', conversationId: id, preferences })
}

export const savedMessages = computed(() => stateFor(displayAccount.value).saved)
export function messageWasDeleted(conversationId: number, messageId: number) {
  return messageId <= (stateFor(currentAccount()).deletedHistory?.[conversationId] || 0)
}

export function discardDeletedSavedMessages(conversationId: number, cutoff: number) {
  const account = currentAccount()
  if (!account || messageWasDeleted(conversationId, cutoff)) return
  const state = stateFor(account)
  state.deletedHistory ||= {}
  state.deletedHistory[conversationId] = cutoff
  state.saved = state.saved.filter(item => item.conversationId !== conversationId || Number(item.message.id) > cutoff)
  state.pending = state.pending.filter(change => change.conversationId !== conversationId || !change.messageId || change.messageId > cutoff)
  persist(account)
}

export function hasSavedMessage(conversationId: number, messageId: number | string, todo = false) {
  const key = `${conversationId}:${Number(messageId)}:${todo}`
  return savedMessages.value.some(item => item.key === key)
}

export function saveMessage(message: Omit<SavedMessage['message'], 'id'> & { id: number | string },
                            conversationId: number, todo = false) {
  updatePersonalChatAccount()
  const messageId = Number(message.id)
  if (!displayAccount.value || !Number.isSafeInteger(messageId) || messageWasDeleted(conversationId, messageId)) return 'unavailable'
  if (hasSavedMessage(conversationId, messageId, todo)) return 'existing'
  enqueue({ operation: 'SAVE', conversationId, messageId, todo,
    preview: { id: messageId, content: message.content?.slice(0, 1000), createTime: message.createTime } })
  return 'saved'
}

export function removeSavedMessage(key: string) {
  updatePersonalChatAccount()
  const item = savedMessages.value.find(entry => entry.key === key)
  if (item) enqueue({ operation: 'REMOVE', conversationId: item.conversationId, messageId: Number(item.message.id), todo: item.todo })
}
export function setTaskDone(key: string, done: boolean) {
  updatePersonalChatAccount()
  const item = savedMessages.value.find(entry => entry.key === key)
  if (item?.todo) enqueue({ operation: 'DONE', conversationId: item.conversationId, messageId: Number(item.message.id), todo: true, done })
}

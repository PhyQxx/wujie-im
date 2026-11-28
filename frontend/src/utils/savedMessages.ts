import { ref } from 'vue'
import type { Message } from '@/types'
export interface SavedMessage { key: string; message: Message; conversationId: number; todo: boolean; done: boolean }
export const savedMessages = ref<SavedMessage[]>([])
function storageKey() { return `im:saved:${localStorage.getItem('userId')}` }
export function loadSavedMessages() {
  try { savedMessages.value = JSON.parse(localStorage.getItem(storageKey()) || '[]') } catch { savedMessages.value = [] }
}
function persist() { localStorage.setItem(storageKey(), JSON.stringify(savedMessages.value)) }
export function saveMessage(message: Message, conversationId: number, todo = false) {
  loadSavedMessages()
  const key = `${conversationId}:${message.id}:${todo}`
  if (!savedMessages.value.some(item => item.key === key)) {
    savedMessages.value.unshift({ key, message: { ...message }, conversationId, todo, done: false })
    persist()
  }
}
export function removeSavedMessage(key: string) { savedMessages.value = savedMessages.value.filter(item => item.key !== key); persist() }
export function setTaskDone(key: string, done: boolean) { const item = savedMessages.value.find(item => item.key === key); if (item) { item.done = done; persist() } }

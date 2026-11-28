import { reactive } from 'vue'
interface Preference { pinned?: boolean; muted?: boolean; draft?: string }
const cache = reactive<Record<string, Preference>>({})
function key(id: number) { return `im:conversation:${localStorage.getItem('userId')}:${id}` }
export function conversationPreference(id: number): Preference {
  const storageKey = key(id)
  if (!cache[storageKey]) {
    try { cache[storageKey] = JSON.parse(localStorage.getItem(storageKey) || '{}') || {} }
    catch { cache[storageKey] = {} }
  }
  return cache[storageKey]
}
export function saveConversationPreference(id: number, patch: Preference) {
  const value = conversationPreference(id)
  Object.assign(value, patch)
  try { localStorage.setItem(key(id), JSON.stringify(value)) } catch { /* storage unavailable */ }
}

import request from '@/utils/request'

export interface UserPreferences {
  message: boolean
  sound: boolean
  desktop: boolean
  showOnline: boolean
  allowPm: boolean
}

const defaults: UserPreferences = { message: true, sound: false, desktop: false, showOnline: true, allowPm: true }
let cacheRevision = 0
let pending: { accountId: string; controller: AbortController; result: Promise<UserPreferences> } | undefined

function preferenceKey(accountId: string | null) {
  return `im:preferences:${accountId}`
}

function cachedPreferences(accountId: string | null): UserPreferences | undefined {
  try {
    const raw = localStorage.getItem(preferenceKey(accountId))
    if (!raw) return
    const value = JSON.parse(raw)
    if (value && typeof value === 'object' && !Array.isArray(value)) return { ...defaults, ...value }
  } catch { /* 等待服务端补齐无效缓存。 */ }
}

export function readUserPreferences(): UserPreferences {
  return cachedPreferences(localStorage.getItem('userId')) ?? { ...defaults }
}

export function writeUserPreferences(value: UserPreferences, accountId: string) {
  if (accountId !== localStorage.getItem('userId')) return
  localStorage.setItem(preferenceKey(accountId), JSON.stringify(value))
  cacheRevision++
}

export function cancelUserPreferencesSync() {
  pending?.controller.abort()
  pending = undefined
}

function loadPreferences(accountId: string) {
  if (pending?.accountId === accountId) return pending
  cancelUserPreferencesSync()

  const controller = new AbortController()
  const key = preferenceKey(accountId)
  const cached = localStorage.getItem(key)
  const revision = cacheRevision
  const result = request.get('/user/preferences', { silent: true, accountId, signal: controller.signal })
    .then(response => {
      if (controller.signal.aborted || accountId !== localStorage.getItem('userId')) return { ...defaults }
      // 设置页或同账号的其他标签页可能在 GET 等待期间保存了更新。
      if (cacheRevision === revision && localStorage.getItem(key) === cached) {
        writeUserPreferences(response.data, accountId)
      }
      return readUserPreferences()
    })
    .finally(() => {
      if (pending?.controller === controller) pending = undefined
    })
  return pending = { accountId, controller, result }
}

export function syncUserPreferences(): Promise<UserPreferences> {
  const accountId = localStorage.getItem('userId')
  return accountId ? loadPreferences(accountId).result : Promise.resolve({ ...defaults })
}

export function withUserPreferencesReady(notify: () => void) {
  const accountId = localStorage.getItem('userId')
  if (!accountId) return
  if (cachedPreferences(accountId)) {
    notify()
    return
  }

  // 首次登录没有缓存时，正文和未读照常更新，只有提示要等生效偏好。
  const { result, controller } = loadPreferences(accountId)
  void result.then(() => {
    if (!controller.signal.aborted && accountId === localStorage.getItem('userId')) notify()
  }).catch(() => { /* 尚未取得服务端偏好，保留关闭提示的默认行为。 */ })
}

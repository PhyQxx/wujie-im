const CHANNEL_NAME = 'wujie-im/unread-sync'
const BROADCAST_THROTTLE_MS = 200

let channel: BroadcastChannel | null = null
let throttleTimer: ReturnType<typeof setTimeout> | null = null
const listeners = new Set<() => void>()

function ensureChannel(): BroadcastChannel | null {
  if (channel || typeof BroadcastChannel === 'undefined') return channel
  channel = new BroadcastChannel(CHANNEL_NAME)
  channel.onmessage = () => listeners.forEach(fn => fn())
  return channel
}

// 读操作发生在本标签页后广播一次，其他标签页据此全量补偿未读数
export function notifyUnreadChanged() {
  const ch = ensureChannel()
  if (!ch) return
  if (throttleTimer !== null) return
  throttleTimer = setTimeout(() => {
    throttleTimer = null
    try {
      ch.postMessage(Date.now())
    } catch { /* 标签页关闭等场景下广播失败可忽略 */ }
  }, BROADCAST_THROTTLE_MS)
}

export function onUnreadChanged(handler: () => void): () => void {
  listeners.add(handler)
  ensureChannel()
  return () => {
    listeners.delete(handler)
    if (listeners.size === 0 && channel) {
      channel.close()
      channel = null
    }
  }
}

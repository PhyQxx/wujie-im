export const BASE_TITLE = '無界 IM'
export const UNREAD_DISPLAY_MAX = 99

export function formatUnreadTitle(count: number | undefined): string {
  const total = count || 0
  if (total <= 0) return BASE_TITLE
  const label = total > UNREAD_DISPLAY_MAX ? '99+' : String(total)
  return `(${label}) ${BASE_TITLE}`
}

import dayjs from 'dayjs'

/** Use calendar dates in the viewer's local timezone. */
export function formatMessageTime(time?: string | null, now = dayjs()): string {
  if (!time) return ''
  const date = dayjs(time)
  if (!date.isValid()) return ''
  if (date.isSame(now, 'day')) return date.format('HH:mm')
  return date.format(date.isSame(now, 'year') ? 'MM-DD HH:mm' : 'YYYY-MM-DD HH:mm')
}

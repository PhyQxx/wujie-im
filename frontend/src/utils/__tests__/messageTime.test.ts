import { describe, expect, it } from 'vitest'
import dayjs from 'dayjs'
import { formatMessageTime } from '../messageTime'

describe('message timestamps', () => {
  const now = dayjs('2026-11-27T00:05:00')
  it('shows only time for today', () => {
    expect(formatMessageTime('2026-11-27T00:01:00', now)).toBe('00:01')
  })
  it('shows a date across midnight, even minutes earlier', () => {
    expect(formatMessageTime('2026-11-26T23:59:00', now)).toBe('11-26 23:59')
  })
  it('includes the year for older years', () => {
    expect(formatMessageTime('2025-11-27T09:30:00', now)).toBe('2025-11-27 09:30')
  })
  it('includes the year across New Year', () => {
    expect(formatMessageTime('2025-12-31T23:59:00', dayjs('2026-01-01T00:01:00'))).toBe('2025-12-31 23:59')
  })
  it('handles absent or invalid timestamps', () => {
    for (const value of [undefined, null, '', 'invalid']) expect(formatMessageTime(value, now)).toBe('')
  })
})

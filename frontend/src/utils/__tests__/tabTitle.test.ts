import { describe, expect, it } from 'vitest'
import { formatUnreadTitle } from '../tabTitle'

describe('tab title unread count', () => {
  it('keeps base title when there is no unread', () => {
    expect(formatUnreadTitle(0)).toBe('無界 IM')
  })
  it('shows count prefix for unread', () => {
    expect(formatUnreadTitle(3)).toBe('(3) 無界 IM')
  })
  it('shows 99+ above the badge cap', () => {
    expect(formatUnreadTitle(99)).toBe('(99) 無界 IM')
    expect(formatUnreadTitle(100)).toBe('(99+) 無界 IM')
    expect(formatUnreadTitle(1234)).toBe('(99+) 無界 IM')
  })
  it('handles missing counts as zero', () => {
    expect(formatUnreadTitle(undefined)).toBe('無界 IM')
  })
})

import { describe, expect, it } from 'vitest'
import { splitReceiptMembers, type ReadReceiptMember } from '../readReceipts'

const member = (userId: number, lastReadId: number): ReadReceiptMember =>
  ({ userId, nickname: `成员${userId}`, lastReadId })

describe('splitReceiptMembers', () => {
  it('splits members by whether their watermark covers the message', () => {
    const members = [member(2, 13), member(3, 10), member(4, 13)]
    const { read, unread } = splitReceiptMembers(members, 12, 1)
    expect(read.map(m => m.userId)).toEqual([2, 4])
    expect(unread.map(m => m.userId)).toEqual([3])
  })

  it('excludes the sender from both lists', () => {
    const members = [member(1, 99), member(2, 4)]
    const { read, unread } = splitReceiptMembers(members, 5, 1)
    expect(read).toEqual([])
    expect(unread.map(m => m.userId)).toEqual([2])
  })

  it('treats members without a watermark as unread', () => {
    const members = [{ userId: 2, nickname: '成员2' }]
    const { read, unread } = splitReceiptMembers(members, 8, 1)
    expect(read).toEqual([])
    expect(unread).toHaveLength(1)
  })
})

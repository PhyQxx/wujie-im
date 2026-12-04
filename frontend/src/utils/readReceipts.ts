export interface ReadReceiptMember {
  userId: number
  nickname: string
  avatar?: string
  lastReadId: number
}

export interface ReceiptSplit {
  read: ReadReceiptMember[]
  unread: ReadReceiptMember[]
}

export function splitReceiptMembers(members: ReadReceiptMember[], messageId: number, senderId: number): ReceiptSplit {
  const threshold = Number(messageId)
  const read: ReadReceiptMember[] = []
  const unread: ReadReceiptMember[] = []
  for (const member of members) {
    if (Number(member.userId) === Number(senderId)) continue
    ;(Number(member.lastReadId) >= threshold ? read : unread).push(member)
  }
  return { read, unread }
}

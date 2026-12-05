export const reportReasons = [
  { value: 'SPAM', label: '垃圾广告' },
  { value: 'HARASSMENT', label: '骚扰或辱骂' },
  { value: 'UNSAFE', label: '有害内容' },
  { value: 'OTHER', label: '其他' }
]

export const reportStatuses = { PENDING: '处理中', RESOLVED: '已处理', DISMISSED: '未采纳' }

export interface ChannelReport {
  id: string
  reporterId?: string
  channelId: string
  messageId?: string
  reason: string
  explanation?: string
  status: keyof typeof reportStatuses
  resolution?: string
  createdAt: string
  resolvedAt?: string
}

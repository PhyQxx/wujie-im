import request from '@/utils/request'

export const channelStatusLabels = { ACTIVE: '正常', SUSPENDED: '已暂停', DISSOLVED: '已解散' } as const
export const channelActionLabels = { SUSPEND: '暂停频道', RESTORE: '恢复频道', DISSOLVE: '强制解散' } as const
export type ChannelStatus = keyof typeof channelStatusLabels
export type ChannelAction = keyof typeof channelActionLabels

export interface AdminChannelRow {
  id: string
  name: string
  type: 'PUBLIC' | 'PRIVATE'
  ownerId: string
  memberCount: number
  status: ChannelStatus
  needAudit?: 0 | 1
  createTime?: string
  description?: string
}

export interface ChannelAuditRow {
  actionId: string
  channelId: string
  actorId: string
  origin: 'PLATFORM' | 'OWNER'
  action: ChannelAction
  fromStatus: ChannelStatus
  toStatus: ChannelStatus
  internalReason: string | null
  publicExplanation: string | null
  occurredAt: string
  result: 'SUCCESS'
}

export interface ChannelActionInput {
  action: ChannelAction
  expectedVersion: string
  confirmChannelId?: string
  internalReason: string
  publicExplanation: string
}

interface Page<T> { items: T[]; total: number; page: number; size: number }

export const channelAdminApi = {
  async list(params: { page: number; id?: string; keyword?: string; type?: string; status?: string; needAudit?: string }) {
    const response = await request.get('/admin/channels', { params, silent: true })
    return response.data as Page<AdminChannelRow>
  },
  async detail(id: string) {
    const response = await request.getWithHeaders<AdminChannelRow>(`/admin/channels/${id}`, { silent: true })
    const version = response.headers['x-channel-moderation-version']
    if (typeof version !== 'string' || !/^\d+$/.test(version)) throw new Error('频道版本读取失败')
    return { item: response.result.data, version }
  },
  apply: (id: string, input: ChannelActionInput, key: string) =>
    request.post(`/admin/channels/${id}/actions`, input, { headers: { 'Idempotency-Key': key }, silent: true }),
  async audit(params: { page: number; channelId?: string; action?: ChannelAction; origin?: string }) {
    const response = await request.get('/admin/channel-actions', { params, silent: true })
    return response.data as Page<ChannelAuditRow>
  },
}

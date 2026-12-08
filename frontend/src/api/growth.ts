import request from '@/utils/request'

export interface LedgerEntry {
  ledgerId: string
  type: string
  delta: string
  balanceAfter: string
  createdAt: string
  actorUserId?: string
  reason?: string
}
export interface LedgerPage { items: LedgerEntry[]; nextCursor: string | null }
export interface Task {
  key: 'DAILY_AI_CHAT' | 'WEEKLY_CHECKIN'
  periodStart: string
  endsAt: string
  target: number
  progress: number
  credit: number
  state: 'IN_PROGRESS' | 'CLAIMABLE' | 'CLAIMED'
}
export interface CreditOverview {
  balance: string
  serverTime: string
  checkin: { signDate: string; done: boolean; credit: number; endsAt: string }
  tasks: Task[]
}
export type Channel = 'EMAIL' | 'SMS'
export interface Activation {
  status: string
  firstAiCompleted: boolean
  verificationCompleted: boolean
  availableVerificationChannels: Channel[]
}
export interface InvitationOverview {
  shareUrl: string | null
  registeredCount: number
  pendingCount: number
  activatedCount: number
  rewardedCount: number
  totalInviteCredit: string
  weekStart: string
  weekRewardedCount: number
  weekRewardLimit: number
  activation: Activation | null
}
export interface Challenge { challengeId: string; expiresAt: string; resendAt: string; maskedTarget: string }

export function actionId() {
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), byte => byte.toString(16).padStart(2, '0')).join('')
}

// 签到/领取成功后广播，侧边栏入口等常驻组件据此刷新，避免回到侧边栏仍显示旧状态
export const CREDITS_CHANGED_EVENT = 'wujie:credits-changed'

export function notifyCreditsChanged() {
  window.dispatchEvent(new Event(CREDITS_CHANGED_EVENT))
}

export function growthTime(value?: string | null) {
  return value ? new Intl.DateTimeFormat('zh-CN', {
    timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', hourCycle: 'h23'
  }).format(new Date(value)) : '—'
}

export const creditNames: Record<string, string> = {
  SIGNUP_GRANT: '新人赠送', CHECKIN_GRANT: '每日签到', TASK_GRANT: '任务奖励',
  INVITE_GRANT: '邀请奖励', AI_RESERVE: 'AI 调用', AI_REFUND: 'AI 调用退回', ADMIN_ADJUST: '后台调整'
}

export const rewardStates: Record<string, string> = {
  PENDING: '待激活', PROCESSING: '结算中', REWARDED: '已发奖', WEEKLY_CAP_REACHED: '已激活，周上限已满',
  IDENTITY_ALREADY_USED: '当前验证身份已用于其他邀请', INELIGIBLE: '不符合发奖资格'
}

export const growthApi = {
  available: () => request.get('/auth/growth/available', { silent: true }),
  ssoAvailable: () => request.get('/auth/sso/available', { silent: true }),
  preview: (code: string) => request.get('/auth/invitations/preview', { params: { code }, silent: true }),
  invitations: () => request.get('/invitations/me', { silent: true }),
  rotate: (requestId: string) => request.post('/invitations/me/rotate', { requestId }),
  send: (channel: Channel, target: string) =>
    request.post('/invitations/me/verification/send', { channel, target }, { timeout: 20000 }),
  confirm: (challengeId: string, code: string) =>
    request.post('/invitations/me/verification/confirm', { challengeId, code }),
  overview: () => request.get('/ai-credits/me', { silent: true }),
  checkin: (signDate: string) => request.post('/ai-credits/me/checkin', { signDate }),
  claim: (task: Task) => request.post(`/ai-credits/me/tasks/${task.key}/claim`, { periodStart: task.periodStart }),
  ledger: (cursor?: string | null) => request.get('/ai-credits/me/ledger', { params: { cursor } }),
  registrations: (params: Record<string, string | undefined | null>) => request.get('/admin/registrations', { params }),
  registration: (userId: string) => request.get(`/admin/registrations/${userId}`),
  adminCredits: (userId: string, params?: Record<string, string | null>) =>
    request.get(`/admin/ai-credits/users/${userId}`, { params }),
  adjust: (userId: string, requestId: string, delta: number, reason: string) =>
    request.post(`/admin/ai-credits/users/${userId}/adjustments`, { requestId, delta, reason }),
  policies: (cursor?: string | null) => request.get('/admin/reward-policies', { params: { cursor } }),
  savePolicy: (scope: string, expectedVersion: string, values: Record<string, number>, reason: string) =>
    request.put(`/admin/reward-policies/${scope}`, { expectedVersion, values, reason })
}

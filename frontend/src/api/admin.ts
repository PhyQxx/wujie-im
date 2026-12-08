import { actionId } from '@/api/growth'
import request from '@/utils/request'

export type SmtpSecurity = 'STARTTLS' | 'SSL' | 'NONE'
export type SmtpSettings = {
  host: string
  port: number | undefined
  security: SmtpSecurity
  auth: boolean
  username: string
  from: string
}
export type SmtpSettingsView = SmtpSettings & {
  passwordConfigured: boolean
  source: 'ADMIN' | 'UNCONFIGURED'
}

export type AiRequestLogRow = {
  id: number
  createTime: string
  userId: number
  kind: string
  inputScope?: string | null
  sourceMessageId?: number | null
  configId?: number | null
  provider?: string | null
  model?: string | null
  status: string
  error?: string | null
  durationMs: number
  totalTokens: number
  historySize: number
  systemPrompt?: string | null
  requestInput?: string | null
  reply?: string | null
}

export type AiRequestLogQuery = {
  page?: number
  size?: number
  kind?: string
  provider?: string
  status?: string
  userId?: string | number
  from?: string
  to?: string
}

export const adminApi = {
  // 统计数据
  stats: () => request.get('/admin/stats'),

  // 用户管理
  users: (keyword?: string) =>
    request.get('/admin/users', { params: { keyword } }),
  updateUserStatus: (userId: number, status: number) =>
    request.put(`/admin/users/${userId}/status?status=${status}`),
  resetPassword: (userId: number, password: string) =>
    request.put(`/admin/users/${userId}/password?password=${encodeURIComponent(password)}`),
  updateUser: (userId: number, data: Record<string, string>) =>
    request.put(`/admin/users/${userId}`, data),
  deleteUser: (userId: number) =>
    request.delete(`/admin/users/${userId}`),
  batchDeleteUsers: (userIds: number[]) =>
    request.delete('/admin/users/batch', { data: userIds }),
  register: (data: { username: string; password: string; email?: string }) =>
    request.post('/auth/register', data),

  // 群聊管理
  groups: (keyword?: string) =>
    request.get('/admin/groups', { params: { keyword } }),
  dissolveGroup: (groupId: number) =>
    request.delete(`/admin/groups/${groupId}`),
  groupMessages: (groupId: number, limit?: number, beforeId?: number) =>
    request.get(`/admin/group-messages/${groupId}`, { params: { limit, beforeId } }),

  // 机器人管理
  robots: (keyword?: string) =>
    request.get('/admin/robots', { params: { keyword } }),
  createRobot: (data: { name: string; type: string; ownerId: number }) =>
    request.post('/robot/create', data),
  updateRobot: (robotId: number, data: Record<string, unknown>) =>
    request.put(`/robot/${robotId}`, data),
  deleteRobot: (robotId: number) =>
    request.delete(`/robot/${robotId}`),

  // 敏感词
  sensitiveWords: () => request.get('/admin/sensitive-words'),
  addSensitiveWord: (word: { word: string; level?: number }) =>
    request.post('/admin/sensitive-word', word),
  deleteSensitiveWord: (id: number) =>
    request.delete(`/admin/sensitive-word/${id}`),

  // AI配置
  aiConfigs: (robotId?: number) =>
    request.get('/admin/ai-config', { params: robotId ? { robotId } : {} }),
  testAiConfig: (config: any) => request.post('/admin/ai-config/test', config, { timeout: 90000, headers: { 'Idempotency-Key': actionId() } }),
  saveAiConfig: (config: any) => request.post('/admin/ai-config', config),
  deleteAiConfig: (id: number) => request.delete(`/admin/ai-config/${id}`),

  // AI 请求日志
  aiRequestLogs: (params: AiRequestLogQuery) =>
    request.get<{ items: AiRequestLogRow[]; total: number; page: number; size: number }>('/admin/ai/request-logs', { params }),

  // 系统配置
  systemConfigs: () => request.get('/admin/system-configs'),
  updateSystemConfig: (key: string, value: string) =>
    request.put(`/admin/system-config/${key}`, { value }),
  smtpSettings: () => request.get('/admin/smtp'),
  saveSmtpSettings: (settings: SmtpSettings & { password?: string }) => request.put('/admin/smtp', settings),
  testSmtpConnection: (settings: SmtpSettings & { password?: string }) =>
    request.post('/admin/smtp/test', settings, { timeout: 30000 }),
  clearSmtpSettings: () => request.delete('/admin/smtp')
}

import request from '@/utils/request'

export const authApi = {
  login: (username: string, password: string) =>
    request.post('/auth/login', { username, password }),

  register: (data: { username: string; password: string; phone?: string; email?: string; nickname?: string; userType?: string; inviteCode?: string }) =>
    request.post('/auth/register', data),

  registerForChannel: (code: string, signupKey: string) =>
    request.post('/auth/channel-signup', { code, signupKey }, { silent: true }),

  sendPasswordResetCode: (username: string, email: string) =>
    request.post('/auth/password-reset/code', { username, email }, { timeout: 30000 }),

  resetPassword: (username: string, email: string, code: string, newPassword: string) =>
    request.post('/auth/password-reset', { username, email, code, newPassword }),

  refreshToken: (refreshToken: string) =>
    request.post('/auth/refresh', { refreshToken }),

  logout: () => request.post('/auth/logout')
}

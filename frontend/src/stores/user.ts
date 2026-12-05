import { defineStore } from 'pinia'
import { ref } from 'vue'
import type { User } from '@/types'
import request from '@/utils/request'
import { authApi } from '@/api/auth'
import { updatePersonalChatAccount } from '@/utils/personalChatState'

export const useUserStore = defineStore('user', () => {
  const currentUser = ref<User | null>(null)
  const token = ref<string>(localStorage.getItem('accessToken') || '')

  function startSession(session: { accessToken: string; refreshToken: string; userId: string; role?: string }) {
    currentUser.value = null
    token.value = session.accessToken
    localStorage.setItem('accessToken', session.accessToken)
    localStorage.setItem('refreshToken', session.refreshToken)
    localStorage.setItem('userId', String(session.userId))
    updatePersonalChatAccount()
    const role = session.role || 'USER'
    localStorage.setItem('userRole', role)
    localStorage.setItem('isAdmin', role === 'ADMIN' ? 'true' : 'false')
  }

  async function login(username: string, password: string) {
    const res = await authApi.login(username, password)
    startSession(res.data)
    await fetchCurrentUser()
    return res
  }

  async function register(username: string, password: string, email?: string, nickname?: string, userType?: string, inviteCode?: string) {
    const res = await authApi.register({ username, password, email, nickname, userType, inviteCode })
    startSession(res.data)
    return res
  }

  async function registerForChannel(code: string) {
    const account = localStorage.getItem('userId')
    const storageKey = `channel-signup:${code}`
    const signupKey = sessionStorage.getItem(storageKey) || Array.from(crypto.getRandomValues(new Uint8Array(32)),
      byte => byte.toString(16).padStart(2, '0')).join('')
    sessionStorage.setItem(storageKey, signupKey)
    const res = await authApi.registerForChannel(code, signupKey)
    if (account !== localStorage.getItem('userId')) throw new Error('当前账号已变化，请重新打开邀请链接')
    startSession(res.data)
    sessionStorage.removeItem(storageKey)
    return res.data.channelId as string
  }

  function hasPendingChannelSignup(code: string) {
    return sessionStorage.getItem(`channel-signup:${code}`) !== null
  }

  async function completeAccountSetup(email: string, password: string) {
    const accountId = localStorage.getItem('userId') || undefined
    await request.put('/user/account-setup', { email, password }, { accountId })
    if (accountId === localStorage.getItem('userId') && currentUser.value) {
      currentUser.value.email = email
      currentUser.value.accountSetupRequired = false
    }
  }

  async function fetchCurrentUser() {
    const userId = localStorage.getItem('userId')
    if (!userId) return
    const res = await request.get(`/user/${userId}`, { accountId: userId })
    if (userId === localStorage.getItem('userId')) currentUser.value = res.data
  }

  async function updateProfile(data: Partial<User>) {
    const userId = localStorage.getItem('userId')
    await request.put('/user/profile', { userId: Number(userId), ...data })
    // 重新获取用户信息以反映更新
    await fetchCurrentUser()
  }

  async function updateAvatar(avatar: string) {
    const accountId = localStorage.getItem('userId')
    if (!accountId) return
    await request.put('/user/profile', { avatar }, { accountId })
    if (accountId === localStorage.getItem('userId') && currentUser.value) currentUser.value.avatar = avatar
  }

  async function updateStatus(status: string) {
    const res = await request.put('/user/status', { status })
    if (currentUser.value) currentUser.value.userStatus = status as any
    return res
  }

  function logout() {
    token.value = ''
    currentUser.value = null
    localStorage.removeItem('accessToken')
    localStorage.removeItem('refreshToken')
    localStorage.removeItem('userId')
    updatePersonalChatAccount()
    localStorage.removeItem('isAdmin')
    localStorage.removeItem('userRole')
  }

  return { currentUser, token, login, register, registerForChannel, hasPendingChannelSignup, completeAccountSetup,
    fetchCurrentUser, updateProfile, updateAvatar, updateStatus, logout }
})

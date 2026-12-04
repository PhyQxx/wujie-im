import { defineStore } from 'pinia'
import { ref } from 'vue'
import type { Notification } from '@/types'
import request from '@/utils/request'
import { notifyUnreadChanged } from '@/utils/crossTabUnread'

export const useNotificationStore = defineStore('notification', () => {
  const notifications = ref<Notification[]>([])
  const unreadCount = ref(0)
  const loading = ref(false)

  async function fetchNotifications(page = 1, size = 20) {
    const accountId = localStorage.getItem('userId')
    if (!accountId) return
    loading.value = true
    try {
      const res = await request.get(`/notification/list/${accountId}`, { params: { page, size }, accountId })
      if (accountId !== localStorage.getItem('userId')) return
      notifications.value = res.data || []
      unreadCount.value = notifications.value.filter(n => !n.isRead).length
      await fetchUnreadCount()
    } finally {
      if (accountId === localStorage.getItem('userId')) loading.value = false
    }
  }

  async function fetchUnreadCount() {
    const accountId = localStorage.getItem('userId')
    if (!accountId) return
    try {
      const res = await request.get(`/notification/unread/${accountId}`, { accountId })
      if (accountId === localStorage.getItem('userId')) unreadCount.value = res.data?.length || 0
    } catch {
      // 未读数拉取失败时保留列表推导值，不影响通知展示
    }
  }

  async function markRead(notificationId: number) {
    const accountId = localStorage.getItem('userId')
    if (!accountId) return
    await request.put(`/notification/read/${notificationId}`, null, { accountId })
    if (accountId !== localStorage.getItem('userId')) return
    const notification = notifications.value.find(item => item.id === notificationId)
    if (notification && !notification.isRead) {
      notification.isRead = true
      unreadCount.value = Math.max(0, unreadCount.value - 1)
    }
    notifyUnreadChanged()
  }

  async function markAllRead() {
    const accountId = localStorage.getItem('userId')
    if (!accountId) return
    await request.put('/notification/read/all', null, { accountId })
    if (accountId !== localStorage.getItem('userId')) return
    notifications.value.forEach(n => n.isRead = true)
    unreadCount.value = 0
    notifyUnreadChanged()
  }

  function appendNotification(n: Notification) {
    notifications.value.unshift(n)
    if (!n.isRead) unreadCount.value++
  }

  function clear() {
    notifications.value = []
    unreadCount.value = 0
    loading.value = false
  }

  return { notifications, unreadCount, loading, fetchNotifications, fetchUnreadCount, markRead, markAllRead, appendNotification, clear }
})

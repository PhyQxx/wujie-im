import { defineStore } from 'pinia'
import { ref } from 'vue'
import type { Announcement } from '@/types'
import { announcementApi } from '@/api/announcement'
import { notifyUnreadChanged } from '@/utils/crossTabUnread'

export const useAnnouncementStore = defineStore('announcement', () => {
  const announcements = ref<Announcement[]>([])
  const unreadList = ref<Announcement[]>([])
  const loading = ref(false)

  async function fetchPublished() {
    const account = localStorage.getItem('userId')
    if (!account) return
    loading.value = true
    try {
      const res = await announcementApi.list(Number(account))
      if (account !== localStorage.getItem('userId')) return
      announcements.value = res.data || []
      unreadList.value = announcements.value.filter(item => !item.isRead)
    } finally {
      if (account === localStorage.getItem('userId')) loading.value = false
    }
  }

  async function fetchUnread() {
    const account = localStorage.getItem('userId')
    if (!account) return
    const res = await announcementApi.unread(Number(account))
    if (account === localStorage.getItem('userId')) unreadList.value = res.data || []
  }

  async function markRead(announcementId: number) {
    const account = localStorage.getItem('userId')
    if (!account) return
    await announcementApi.markRead(announcementId, Number(account))
    if (account !== localStorage.getItem('userId')) return
    notifyUnreadChanged()
    const a = announcements.value.find(a => a.id === announcementId)
    if (a) a.isRead = true
    unreadList.value = unreadList.value.filter(a => a.id !== announcementId)
  }

  function clear() {
    announcements.value = []
    unreadList.value = []
    loading.value = false
  }

  return { announcements, unreadList, loading, fetchPublished, fetchUnread, markRead, clear }
})

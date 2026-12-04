import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

vi.mock('@/utils/request', () => ({ default: { get: vi.fn(), put: vi.fn() } }))

import request from '@/utils/request'
import { useNotificationStore } from '@/stores/notification'

beforeEach(() => {
  setActivePinia(createPinia())
  localStorage.setItem('userId', '1')
  vi.mocked(request.get).mockReset()
})

describe('notification store unread count', () => {
  it('uses the full unread endpoint instead of the first page', async () => {
    vi.mocked(request.get).mockImplementation((url: string) => {
      if (url === '/notification/list/1') return Promise.resolve({ data: [{ id: 1, isRead: false }] }) as any
      if (url === '/notification/unread/1') {
        return Promise.resolve({ data: [{ id: 1 }, { id: 2 }, { id: 3 }] }) as any
      }
      return Promise.resolve({ data: [] }) as any
    })

    const store = useNotificationStore()
    await store.fetchNotifications()

    expect(store.unreadCount).toBe(3)
  })

  it('falls back to the page count when the unread endpoint fails', async () => {
    vi.mocked(request.get).mockImplementation((url: string) => {
      if (url === '/notification/list/1') {
        return Promise.resolve({ data: [{ id: 1, isRead: false }, { id: 2, isRead: true }] }) as any
      }
      return Promise.reject(new Error('network')) as any
    })

    const store = useNotificationStore()
    await store.fetchNotifications()

    expect(store.unreadCount).toBe(1)
    expect(store.loading).toBe(false)
  })
})

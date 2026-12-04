import { expect, test } from '@playwright/test'

test.use({ baseURL: process.env.WUJIE_E2E_FRONTEND_URL || 'http://localhost:3001' })

for (const desktop of [false, true]) {
  test(`announcement inbox combines both entries and keeps their read actions separate (desktop ${desktop})`, async ({ page }) => {
    const createTime = '2026-12-02T10:00:00'
    const announcement = { id: 7, title: '例行维护公告', content: '维护安排', type: 'SYSTEM', isRead: false, createTime }
    const notifications = [
      { id: 7, title: '新的好友申请', content: '有用户申请加你为好友', type: 'FRIEND_REQUEST', isRead: false, createTime },
      { id: 9, title: '作品已发布', content: '表情作品审核结果', type: 'STICKER', isRead: false, createTime }
    ]
    await page.addInitScript(() => {
      localStorage.setItem('accessToken', 'browser-test')
      localStorage.setItem('userId', '1')
    })
    await page.routeWebSocket('**/ws', () => {})
    await page.route(url => url.pathname.startsWith('/api/'), async route => {
      let data: unknown = []
      switch (new URL(route.request().url()).pathname) {
        case '/api/user/1':
          data = { id: 1, username: 'browser_test', role: 'USER' }
          break
        case '/api/desktop/available':
          data = desktop
          break
        case '/api/stickers/available':
          data = { enabled: true, submissions: true, moderation: { permissions: [] } }
          break
        case '/api/announcement/list':
          data = [announcement]
          break
        case '/api/announcement/unread':
          data = announcement.isRead ? [] : [announcement]
          break
        case '/api/announcement/7/read':
          announcement.isRead = true
          break
        case '/api/notification/list/1':
          data = notifications
          break
        case '/api/notification/unread/1':
          data = notifications.filter(notification => !notification.isRead)
          break
        case '/api/notification/read/7':
          notifications[0].isRead = true
          break
        case '/api/notification/read/all':
          notifications.forEach(item => { item.isRead = true })
          break
      }
      await route.fulfill({ json: { code: 200, data } })
    })

    await page.goto('/notification')
    await expect(page).toHaveURL(/\/announcement\?tab=notifications$/)
    await expect(page.getByRole('heading', { name: '公告消息', exact: true })).toBeVisible()
    const nav = page.locator('.sidebar-nav')
    const inbox = nav.getByRole('link', { name: '公告消息', exact: true })
    await expect(inbox).toHaveCount(1)
    await expect(nav.getByRole('link', { name: /^(消息通知|通知公告)$/ })).toHaveCount(0)
    const dialog = page.getByRole('dialog', { name: '新公告通知' })
    await expect(dialog).toBeVisible()
    await expect(inbox).toHaveAttribute('aria-description', '3 条未读')
    await dialog.getByRole('button', { name: '我知道了' }).click()
    await expect(dialog).toBeHidden()
    await expect(inbox).toHaveAttribute('aria-description', '2 条未读')

    await page.getByRole('tab', { name: '平台公告' }).click()
    await expect(page).toHaveURL(/\/announcement$/)
    await page.getByRole('button', { name: /例行维护公告/ }).click()
    const detail = page.getByRole('dialog', { name: '例行维护公告' })
    await expect(detail.getByText('维护安排')).toBeVisible()
    await detail.getByRole('button', { name: '我知道了' }).click()
    await expect(detail).toBeHidden()

    await page.getByRole('tab', { name: /消息通知/ }).click()
    await page.getByRole('button', { name: /新的好友申请/ }).click()
    await expect(page).toHaveURL(/\/contacts$/)
    await expect(inbox).toHaveAttribute('aria-description', '1 条未读')
    await page.goto('/notification')
    await page.getByRole('button', { name: '全部已读' }).click()
    await expect(page.getByRole('button', { name: '全部已读' })).toHaveCount(0)
    await expect(inbox).not.toHaveAttribute('aria-description', /条未读/)
    await expect(page.getByRole('button', { name: /作品已发布/ })).toBeVisible()
  })
}

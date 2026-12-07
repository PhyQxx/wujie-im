import { expect, test, type Page } from '@playwright/test'

const baseURL = process.env.WUJIE_E2E_FRONTEND_URL || 'http://localhost:3001'
test.use({ baseURL })

interface MockChannel {
  id: number
  name: string
  unreadCount: number
  discussionUnread: number
}

async function mockApp(page: Page, channel: MockChannel) {
  await page.addInitScript((uid: number) => {
    localStorage.setItem('accessToken', 'e2e-token')
    localStorage.setItem('userId', String(uid))
    localStorage.setItem(`im:preferences:${uid}`, JSON.stringify({ message: true, desktop: false, sound: false, showOnline: true, allowPm: true }))
  }, 1)

  await page.routeWebSocket('**/ws', () => {})
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const p = new URL(route.request().url()).pathname
    let data: unknown = []
    if (p === '/api/desktop/available') data = true
    else if (p === '/api/user/1') data = { id: 1, username: 'owner_lin', nickname: '林频道主', role: 'USER' }
    else if (p === '/api/user/preferences') data = { message: true, desktop: false, sound: false, showOnline: true, allowPm: true }
    else if (p === '/api/conversation/list/1') data = []
    else if (p === '/api/conversation/personal-state/sync') data = { preferences: {}, saved: [] }
    else if (p === '/api/channel/list') data = [{
      description: '频道说明', type: 'PUBLIC', category: 'PRODUCT', needAudit: 0,
      ownerId: 1, role: 'OWNER', memberCount: 3, conversationId: 101,
      pinned: false, muted: false, status: 'ACTIVE', moderationVersion: '0',
      ...channel
    }]
    else if (p === '/api/sticker/availability') data = { enabled: false }
    await route.fulfill({ json: { code: 200, data } })
  })
}

test('频道列表项并排显示广播与讨论未读角标且颜色区分', async ({ page }) => {
  await mockApp(page, { id: 10, name: '牛马俱乐部', unreadCount: 3, discussionUnread: 2 })
  await page.goto('/channels')

  const item = page.locator('.channel-item').first()
  await expect(item).toContainText('牛马俱乐部')
  await expect(item.locator('.badge-broadcast')).toHaveText('3')
  await expect(item.locator('.badge-discussion')).toHaveText('2')

  const broadcastBg = await item.locator('.badge-broadcast').evaluate((el: HTMLElement) => getComputedStyle(el).backgroundColor)
  const discussionBg = await item.locator('.badge-discussion').evaluate((el: HTMLElement) => getComputedStyle(el).backgroundColor)
  expect(broadcastBg).not.toBe(discussionBg)
})

test('广播与讨论均无未读时不显示角标', async ({ page }) => {
  await mockApp(page, { id: 10, name: '牛马俱乐部', unreadCount: 0, discussionUnread: 0 })
  await page.goto('/channels')

  const item = page.locator('.channel-item').first()
  await expect(item).toContainText('牛马俱乐部')
  await expect(item.locator('.badge-broadcast')).toHaveCount(0)
  await expect(item.locator('.badge-discussion')).toHaveCount(0)
})

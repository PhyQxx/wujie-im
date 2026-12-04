import { expect, test } from '@playwright/test'

const baseURL = process.env.WUJIE_E2E_FRONTEND_URL || 'http://localhost:3001'
test.use({ baseURL })

test('group messages show read receipts with member list', async ({ page }) => {
  const conversation = {
    id: 4, type: 'GROUP', typeId: 100, userId: 1, unreadCount: 0,
    groupInfo: { id: 100, name: '测试群聊', type: 'PUBLIC', ownerId: 1, needAudit: false }
  }
  const createTime = new Date().toISOString()
  const messages = [
    { id: 12, conversationId: 5, senderId: 2, senderName: '同事', content: '到', contentType: 'TEXT', status: 'SENT', createTime },
    { id: 13, conversationId: 4, senderId: 1, content: '我发的群消息', contentType: 'TEXT', status: 'SENT', createTime }
  ]
  const receipts = [
    { userId: 1, nickname: '我', lastReadId: 13 },
    { userId: 2, nickname: '同事', lastReadId: 13 },
    { userId: 3, nickname: '小李', lastReadId: 10 }
  ]
  await page.addInitScript(() => {
    localStorage.setItem('accessToken', 'browser-test')
    localStorage.setItem('userId', '1')
  })
  await page.routeWebSocket('**/ws', () => {})
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const { pathname } = new URL(route.request().url())
    let data: unknown = []
    if (pathname === '/api/desktop/available') data = false
    if (pathname === '/api/user/1') data = { id: 1, username: 'browser_test', role: 'USER' }
    if (pathname === '/api/conversation/list/1') data = [conversation]
    if (pathname === '/api/conversation/4/messages') data = messages
    if (pathname === '/api/message/read-receipts/4') data = receipts
    if (pathname === '/api/conversation/personal-state/sync') data = { preferences: {}, saved: [] }
    await route.fulfill({ json: { code: 200, data } })
  })

  await page.goto('/conversation')
  await page.getByText('测试群聊', { exact: true }).click()
  await expect(page.locator('.message-row')).toHaveCount(2)

  const outgoing = page.locator('.message-row.outgoing')
  await expect(outgoing.locator('.read-receipt')).toHaveText('1人已读')
  await expect(page.locator('.message-row.incoming .read-receipt')).toHaveCount(0)

  await outgoing.locator('.read-receipt').hover()
  const popover = page.locator('.receipt-popover')
  await expect(popover.getByText('已读 1')).toBeVisible()
  await expect(popover.getByText('同事', { exact: true })).toBeVisible()
  await expect(popover.getByText('未读 1')).toBeVisible()
  await expect(popover.getByText('小李', { exact: true })).toBeVisible()
})

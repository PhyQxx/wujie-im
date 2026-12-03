import { expect, test } from '@playwright/test'
import type { ConversationVisibility } from '../src/types'
import { decrypt } from '../src/utils/crypto'

test.use({ baseURL: process.env.WUJIE_E2E_FRONTEND_URL || 'http://localhost:3001' })

test('the context menu closes, reopens and deletes a conversation', async ({ page }) => {
  let visibility: ConversationVisibility = 'OPEN'
  const conversation = {
    id: 4, type: 'GROUP', typeId: 9, userId: 1, lastMessageContent: '保留的历史消息',
    unreadCount: 0, groupInfo: { id: 9, name: '测试会话群聊' },
  }
  const other = { ...conversation, id: 5, groupInfo: { id: 10, name: '另一个群聊' } }
  const preferences: Record<number, { pinned?: boolean; muted?: boolean }> = {}
  await page.addInitScript(() => {
    localStorage.setItem('accessToken', 'browser-test')
    localStorage.setItem('userId', '1')
  })
  await page.routeWebSocket('**/ws', () => {})
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const url = new URL(route.request().url())
    let data: unknown = []
    switch (url.pathname) {
      case '/api/desktop/available':
        data = false
        break
      case '/api/user/1':
        data = { id: 1, username: 'browser_test', role: 'USER' }
        break
      case '/api/conversation/list/1':
        data = visibility === 'DELETED' ? [other] : [{ ...conversation, visibility }, other]
        break
      case '/api/conversation/4/messages':
        data = visibility === 'DELETED' ? [] : [{
          id: 8, conversationId: 4, senderId: 2, content: conversation.lastMessageContent,
          contentType: 'TEXT', status: 'SENT', createTime: new Date().toISOString(),
        }]
        break
      case '/api/conversation/4/visibility':
        visibility = url.searchParams.get('visibility') as ConversationVisibility
        data = { visibility, historyClearedThrough: visibility === 'DELETED' ? 8 : 0 }
        break
      case '/api/conversation/personal-state/sync': {
        const { changes } = JSON.parse(decrypt(route.request().postDataJSON().data))
        for (const change of changes) {
          preferences[change.conversationId] = { ...preferences[change.conversationId], ...change.preferences }
        }
        data = { preferences, saved: [] }
        break
      }
    }
    await route.fulfill({ json: { code: 200, data } })
  })

  await page.goto('/conversation')
  const row = page.locator('.chat-item').filter({ hasText: conversation.groupInfo.name })
  const otherRow = page.locator('.chat-item').filter({ hasText: other.groupInfo.name })
  const menu = page.locator('.el-dropdown__popper:visible')
  const heading = page.getByRole('heading', { name: '消息', exact: true })

  await page.setViewportSize({ width: 480, height: 350 })
  await expect(otherRow).toBeVisible()
  const edgeRow = (await otherRow.boundingBox())!
  await otherRow.click({ button: 'right', position: { x: edgeRow.width - 10, y: edgeRow.height / 2 } })
  await expect(menu).toHaveAttribute('data-popper-placement', 'top-start')
  await expect.poll(async () => {
    const bounds = await menu.boundingBox()
    return !!bounds && bounds.x >= 0 && bounds.x + bounds.width <= 480 &&
      bounds.y >= 0 && bounds.y + bounds.height <= edgeRow.y + edgeRow.height / 2
  }).toBe(true)
  await heading.click()
  await expect(menu).toHaveCount(0)
  await page.setViewportSize({ width: 1280, height: 900 })

  await otherRow.press('Shift+F10')
  await expect(otherRow).toHaveAttribute('aria-expanded', 'true')
  await heading.click()
  await expect(menu).toHaveCount(0)

  await row.click()
  await expect(page.locator('.message-row')).toContainText(conversation.lastMessageContent)
  const rowBounds = (await row.boundingBox())!
  for (const position of [{ x: 40, y: 18 }, { x: 185, y: 37 }]) {
    await page.mouse.click(rowBounds.x + position.x, rowBounds.y + position.y, { button: 'right' })
    await expect.poll(async () => {
      const bounds = await menu.boundingBox()
      return !!bounds && Math.abs(bounds.x - rowBounds.x - position.x) <= 2 &&
        Math.abs(bounds.y - rowBounds.y - position.y - 4) <= 2
    }).toBe(true)
  }
  for (const name of ['置顶', '免打扰', '关闭会话', '删除会话']) {
    await expect(page.getByRole('menuitem', { name, exact: true })).toBeVisible()
  }
  await otherRow.click({ button: 'right' })
  await expect(otherRow).toHaveAttribute('aria-expanded', 'true')
  await expect(row).toHaveAttribute('aria-expanded', 'false')
  await expect(page.getByRole('menuitem', { name: '关闭会话', exact: true })).toHaveCount(1)
  await row.click({ button: 'right' })
  await expect(row).toHaveAttribute('aria-expanded', 'true')
  await expect(otherRow).toHaveAttribute('aria-expanded', 'false')
  await expect(page.getByRole('menuitem', { name: '置顶', exact: true })).toHaveCount(1)
  await page.getByRole('menuitem', { name: '置顶', exact: true }).click()
  await expect(row).toContainText('已置顶')
  await row.click({ button: 'right' })
  await page.getByRole('menuitem', { name: '免打扰', exact: true }).click()
  await expect(row).toContainText('免打扰')
  await row.click({ button: 'right' })
  await page.getByRole('menuitem', { name: '关闭会话', exact: true }).click()
  await expect(row).toHaveCount(0)
  await expect(page.locator('.message-row')).toHaveCount(0)

  await page.getByRole('button', { name: '已关闭', exact: true }).click()
  await row.click({ button: 'right' })
  await page.getByRole('menuitem', { name: '重新打开会话' }).click()
  await expect(page.locator('.message-row')).toContainText(conversation.lastMessageContent)

  await row.click({ button: 'right' })
  await page.getByRole('menuitem', { name: '删除会话', exact: true }).click()
  await page.getByRole('dialog').getByRole('button', { name: '取消', exact: true }).click()
  await expect(row).toBeVisible()
  await row.click({ button: 'right' })
  await page.getByRole('menuitem', { name: '删除会话', exact: true }).click()
  await page.getByRole('dialog').getByRole('button', { name: '删除', exact: true }).click()
  await expect(row).toHaveCount(0)
  await expect(page.locator('.message-row')).toHaveCount(0)
  await page.reload()
  await expect(otherRow).toBeVisible()
  await expect(row).toHaveCount(0)
  expect(visibility).toBe('DELETED')
})

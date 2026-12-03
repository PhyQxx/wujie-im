import { expect, test, type Page } from '@playwright/test'
import { decrypt } from '../src/utils/crypto'

const baseURL = process.env.WUJIE_E2E_FRONTEND_URL || 'http://localhost:3001'
test.use({ baseURL })

test('switching conversations keeps read receipts within the selected chat', async ({ page }) => {
  const conversations = [
    { id: 4, type: 'SINGLE', typeId: 2, userId: 1, targetUser: { id: 2, username: '第一位联系人' } },
    { id: 5, type: 'SINGLE', typeId: 3, userId: 1, targetUser: { id: 3, username: '第二位联系人' } }
  ]
  const reads: Array<{ conversationId: number; messageId: number }> = []
  let releaseHistory!: () => void
  const waitForHistory = new Promise<void>(resolve => { releaseHistory = resolve })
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
    if (pathname === '/api/conversation/list/1') data = conversations
    if (pathname === '/api/conversation/personal-state/sync') data = { preferences: {}, saved: [] }
    if (pathname === '/api/conversation/4/messages' || pathname === '/api/conversation/5/messages') {
      const first = pathname === '/api/conversation/4/messages'
      if (!first) await waitForHistory
      data = [{ id: first ? 12 : 23, conversationId: first ? 14 : 15, senderId: first ? 2 : 3,
        content: first ? '第一段聊天消息' : '第二段聊天消息', contentType: 'TEXT', status: 'SENT', createTime: new Date().toISOString() }]
    }
    if (pathname === '/api/message/read') {
      const { conversationId, messageId } = JSON.parse(decrypt(route.request().postDataJSON().data))
      reads.push({ conversationId, messageId })
      if (messageId !== (conversationId === 4 ? 12 : 23)) {
        await route.fulfill({ json: { code: 403, msg: '消息不属于当前会话' } })
        return
      }
    }
    await route.fulfill({ json: { code: 200, data } })
  })

  await page.goto('/conversation')
  await page.getByText('第一位联系人', { exact: true }).click()
  await expect(page.locator('.message-row')).toHaveText(/第一段聊天消息/)
  await expect.poll(() => reads).toContainEqual({ conversationId: 4, messageId: 12 })

  const historyRequest = page.waitForRequest('**/api/conversation/5/messages')
  try {
    await page.getByText('第二位联系人', { exact: true }).click()
    await historyRequest
    await expect(page.locator('.message-row')).toHaveCount(0, { timeout: 1500 })
    expect(reads.filter(read => read.conversationId === 5)).toEqual([])
  } finally {
    releaseHistory()
  }
  await expect(page.locator('.message-row')).toHaveText(/第二段聊天消息/)
  await expect.poll(() => reads).toContainEqual({ conversationId: 5, messageId: 23 })
  expect(reads.every(read => read.messageId === (read.conversationId === 4 ? 12 : 23))).toBe(true)
  await expect(page.getByText('消息不属于当前会话')).toHaveCount(0)
})

async function openChat(page: Page, desktopEnabled: boolean, stringMessageId = false) {
  const createTime = new Date().toISOString()
  const messages = [
    { id: stringMessageId ? '12' : 12, conversationId: 4, senderId: 2, senderName: '同事', content: '到', contentType: 'TEXT', status: 'SENT', createTime },
    { id: 13, conversationId: 4, senderId: 1, content: '这是一条用来验证窄屏工具条的比较长的消息。'.repeat(4), contentType: 'TEXT', status: 'SENT', createTime }
  ]
  const conversation = { id: 4, type: 'SINGLE', typeId: 2, userId: 1, unreadCount: 0, targetUser: { id: 2, username: '测试联系人' } }
  interface SavedFixture {
    key: string
    conversationId: number
    todo: boolean
    done: boolean
    message: { id: number; content: string; createTime: string }
  }
  const saved: SavedFixture[] = []
  await page.addInitScript(() => {
    localStorage.setItem('accessToken', 'browser-test')
    localStorage.setItem('userId', '1')
  })
  await page.routeWebSocket('**/ws', () => {})
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const { pathname } = new URL(route.request().url())
    let data: unknown = []
    if (pathname === '/api/desktop/available') data = desktopEnabled
    if (pathname === '/api/user/1') data = { id: 1, username: 'browser_test', role: 'USER' }
    if (pathname === '/api/conversation/list/1') data = [conversation]
    if (pathname === '/api/conversation/4/messages') data = messages
    if (pathname === '/api/conversation/personal-state/sync') {
      const payload = JSON.parse(decrypt(route.request().postDataJSON().data))
      for (const change of payload.changes) {
        const key = `${change.conversationId}:${change.messageId}:${change.todo}`
        const existing = saved.find(item => item.key === key)
        if (change.operation === 'DONE' && existing) existing.done = change.done
        if (change.operation !== 'SAVE') continue
        const message = messages.find(item => Number(item.id) === change.messageId)
        if (message && !existing) {
          saved.unshift({ key, conversationId: change.conversationId, todo: change.todo, done: false,
            message: { id: Number(message.id), content: message.content, createTime: message.createTime } })
        }
      }
      data = { preferences: {}, saved }
    }
    await route.fulfill({ json: { code: 200, data } })
  })
  await page.goto('/conversation')
  await page.getByText('测试联系人', { exact: true }).click()
  await expect(page.locator('.message-row')).toHaveCount(2)
  return saved
}

test('short message actions open in one row beside the bubble', async ({ page }, info) => {
  await openChat(page, false)
  const incoming = page.locator('.message-row.incoming')
  const bubble = incoming.locator('.msg-bubble')
  const actions = incoming.locator('.msg-actions')
  await expect(actions).toBeHidden()
  await bubble.hover()
  await expect(actions).toBeVisible()
  await expect(actions.getByRole('button')).toHaveCount(4)
  const icons = await actions.getByRole('button').evaluateAll(buttons => buttons.map(button => ({
    top: button.getBoundingClientRect().top,
    hasIcon: !!button.querySelector('svg'),
    label: button.getAttribute('aria-label')
  })))
  expect(new Set(icons.map(icon => icon.top)).size).toBe(1)
  expect(icons.every(icon => icon.hasIcon && icon.label)).toBe(true)
  const bubbleBounds = await bubble.boundingBox()
  const toolbar = await actions.boundingBox()
  expect(toolbar!.x).toBeGreaterThanOrEqual(bubbleBounds!.x + bubbleBounds!.width)
  await page.screenshot({ path: info.outputPath('message-actions-desktop.png') })
  await actions.getByRole('button', { name: '回复' }).click()
  await expect(page.locator('.reply-banner .reply-content')).toHaveText('到')

  await page.setViewportSize({ width: 375, height: 760 })
  const outgoing = page.locator('.message-row.outgoing')
  await outgoing.focus()
  const narrowToolbar = outgoing.getByRole('group', { name: '消息操作' })
  await expect(narrowToolbar).toBeVisible()
  const narrowBounds = await narrowToolbar.boundingBox()
  const messageBounds = await outgoing.locator('.msg-body').boundingBox()
  expect(narrowBounds!.x).toBeGreaterThanOrEqual(0)
  expect(narrowBounds!.x + narrowBounds!.width).toBeLessThanOrEqual(375)
  expect(narrowBounds!.y + narrowBounds!.height).toBeLessThanOrEqual(messageBounds!.y)
})

test('favorites and tasks show confirmation and are accessible without desktop features', async ({ page }) => {
  const stored = await openChat(page, false, true)
  const message = page.locator('.message-row.incoming')
  await message.locator('.msg-bubble').hover()
  const actions = message.getByRole('group', { name: '消息操作' })
  await actions.getByRole('button', { name: '收藏', exact: true }).click()
  await expect(page.getByText('已收藏，可在「设置 → 收藏待办」查看', { exact: true })).toBeVisible()
  await expect(actions.getByRole('button', { name: '已收藏', exact: true })).toHaveClass(/is-saved/)
  await actions.getByRole('button', { name: '待办', exact: true }).click()
  await expect(actions.getByRole('button', { name: '已加入待办', exact: true })).toHaveClass(/is-saved/)
  await expect.poll(() => stored.length).toBe(2)

  await actions.getByRole('button', { name: '已收藏', exact: true }).click()
  const saved = page.getByRole('region', { name: '收藏待办', exact: true })
  await expect(page).toHaveURL(/\/settings\?section=saved$/)
  await expect(saved.getByRole('heading', { name: '收藏待办' })).toBeVisible()
  await expect(saved.locator('article')).toHaveCount(2)
  await expect(page.getByRole('dialog', { name: '收藏待办' })).toHaveCount(0)

  await page.locator('.settings-nav').getByRole('button', { name: '个人资料', exact: true }).click()
  await expect(page).toHaveURL(/\/settings$/)
  await page.evaluate(() => localStorage.removeItem('im:chat-state:1'))
  await page.reload()
  await expect(page.locator('.sidebar-nav').getByRole('button', { name: '收藏待办', exact: true })).toHaveCount(0)
  const entry = page.locator('.settings-nav').getByRole('button', { name: '收藏待办', exact: true })
  await entry.click()
  await expect(entry).toHaveClass(/active/)
  await expect(saved.locator('article')).toHaveCount(2)
  await saved.getByRole('button', { name: '收藏', exact: true }).click()
  await expect(saved.locator('article')).toHaveCount(1)
  await expect(saved.getByRole('checkbox', { name: '已完成' })).toHaveCount(0)
  await saved.getByRole('button', { name: '待办', exact: true }).click()
  await expect(saved.locator('article')).toHaveCount(1)
  await saved.getByText('已完成', { exact: true }).click()
  await expect(saved.getByRole('checkbox', { name: '已完成' })).toBeChecked()
  await expect.poll(() => stored.find(item => item.todo)?.done).toBe(true)

  await page.setViewportSize({ width: 375, height: 760 })
  expect((await saved.boundingBox())!.width).toBeGreaterThan(250)
  await saved.getByRole('button', { name: '查看来源' }).click()
  await expect(page).toHaveURL(/\/conversation\?conversation=4&message=12$/)
  await expect(page.locator('.message-row.incoming .text-msg')).toHaveText('到')
  await page.getByRole('link', { name: '收藏待办', exact: true }).click()
  await expect(saved).toBeVisible()

})

test.describe('on a touch screen', () => {
  test.use({ viewport: { width: 375, height: 760 }, hasTouch: true, isMobile: true })
  test('opens message actions from the overflow button', async ({ page }) => {
    await openChat(page, true)
    const message = page.locator('.message-row.incoming')
    await expect(message.locator('.msg-actions')).toBeHidden()
    await message.getByRole('button', { name: '消息操作', exact: true }).tap()
    const actions = message.getByRole('group', { name: '消息操作' })
    await expect(actions.getByRole('button', { name: '设提醒' })).toBeVisible()
    await actions.getByRole('button', { name: '回复' }).tap()
    await expect(page.locator('.reply-banner .reply-content')).toHaveText('到')
  })
})

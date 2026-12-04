import { expect, test } from '@playwright/test'

test.use({ baseURL: process.env.WUJIE_E2E_FRONTEND_URL || 'http://localhost:3001' })

for (const availabilityStatus of [200, 404]) {
  test(`global message search opens from settings if desktop features are unavailable (HTTP ${availabilityStatus})`, async ({ page }) => {
    const content = '隔离测试用的历史消息'
    const message = { id: 12, conversationId: 4, senderId: 1, content, contentType: 'TEXT', status: 'SENT' }
    const conversation = { id: 4, type: 'SINGLE', typeId: 2, userId: 1, unreadCount: 0, targetUser: { id: 2, username: '测试联系人' } }

    await page.addInitScript(() => {
      localStorage.setItem('accessToken', 'browser-test')
      localStorage.setItem('userId', '1')
    })
    await page.routeWebSocket('**/ws', () => {})
    await page.route(url => url.pathname.startsWith('/api/'), async route => {
      const path = new URL(route.request().url()).pathname
      if (path === '/api/desktop/available') {
        await route.fulfill({ status: availabilityStatus, json: { code: availabilityStatus, data: false } })
        return
      }
      let data: unknown = []
      if (path === '/api/user/1') data = { id: 1, username: 'browser_test', role: 'USER' }
      if (path === '/api/message/search-all' || path === '/api/conversation/4/messages') data = [message]
      if (path === '/api/conversation/list/1') data = [conversation]
      await route.fulfill({ json: { code: 200, data } })
    })

    await page.goto('/settings')
    const nav = page.locator('.sidebar-nav')
    const searchEntry = nav.getByRole('button', { name: '搜索', exact: true })
    await expect(nav.locator('.nav-section').first().locator('.nav-item')).toHaveText([
      '搜索', '公告消息', '消息', '频道', '联系人', '设置'
    ])
    await expect(searchEntry.locator('svg')).toBeVisible()
    await searchEntry.click()
    const dialog = page.getByRole('dialog', { name: '搜索全部聊天' })
    await dialog.getByPlaceholder('关键词', { exact: true }).fill('历史消息')
    await dialog.getByRole('button', { name: '搜索', exact: true }).click()
    await expect(dialog.getByText(content)).toBeVisible()
    await dialog.getByRole('button', { name: '定位消息' }).click()
    await expect(page).toHaveURL(/\/conversation\?conversation=4&message=12$/)
    await expect(page.locator('.message-row').getByText(content)).toBeVisible()
    await expect(dialog).toBeHidden()
    await expect(page.getByRole('button', { name: '搜索全部', exact: true })).toHaveCount(0)
    await page.setViewportSize({ width: 480, height: 850 })
    await searchEntry.click()
    await expect(dialog).toBeVisible()
  })
}

for (const desktopEnabled of [false, true]) {
  test(`search keeps scrolling inside the result area and displays one page at a time (desktop ${desktopEnabled})`, async ({ page }) => {
    const firstSize = desktopEnabled ? 30 : 50
    const cursors: (string | null)[] = []
    const longText = '这里是一条用来验证搜索结果区域滚动的消息。'.repeat(75)
    function rows(start: number, size: number) {
      return Array.from({ length: size }, (_, index) => {
        const id = start - index
        const text = `定位样本 ${id} ${longText}`
        return desktopEnabled
          ? { id: String(id), conversationId: '4', messageId: String(id), title: '测试会话', kind: 'TEXT', preview: text }
          : { id, conversationId: 4, senderId: 1, content: text, contentType: 'TEXT' }
      })
    }

    await page.addInitScript(() => {
      localStorage.setItem('accessToken', 'browser-test')
      localStorage.setItem('userId', '1')
    })
    await page.routeWebSocket('**/ws', () => {})
    await page.route(url => url.pathname.startsWith('/api/'), async route => {
      const url = new URL(route.request().url())
      let data: unknown = []
      if (url.pathname === '/api/desktop/available') data = desktopEnabled
      if (url.pathname === '/api/user/1') data = { id: 1, username: 'browser_test', role: 'USER' }
      if (url.pathname === '/api/message/search-all') {
        const cursor = url.searchParams.get('beforeId')
        cursors.push(cursor)
        data = cursor ? rows(150, 5) : rows(200, firstSize)
      }
      if (url.pathname === '/api/desktop/search') {
        const category = url.searchParams.get('category')
        const cursor = url.searchParams.get('cursor')
        if (category === 'MESSAGE') cursors.push(cursor)
        data = category !== 'MESSAGE' ? { items: [], nextCursor: null } :
          cursor ? { items: rows(150, 5), nextCursor: null } :
            { items: rows(200, firstSize), nextCursor: '171' }
      }
      await route.fulfill({ json: { code: 200, data } })
    })

    await page.goto('/settings')
    await page.locator('.sidebar-nav').getByRole('button', { name: '搜索', exact: true }).click()
    const dialog = page.getByRole('dialog', { name: desktopEnabled ? '搜索聊天' : '搜索全部聊天', exact: true })
    const keyword = dialog.getByPlaceholder(desktopEnabled ? '搜索关键词' : '关键词', { exact: true })
    await keyword.fill('定位样本')
    if (desktopEnabled) {
      await dialog.getByRole('button', { name: '查看全部' }).click()
    } else {
      await dialog.getByRole('button', { name: '搜索', exact: true }).click()
    }

    const region = dialog.getByRole('region', { name: '搜索结果' })
    const resultRows = region.locator(desktopEnabled ? '.search-row' : '.search-result')
    const pager = dialog.getByRole('navigation', { name: '搜索结果分页' })
    await expect(resultRows).toHaveCount(firstSize)
    await expect(pager).toBeInViewport()
    const panel = dialog.locator('.search-dialog')
    const bounds = await panel.boundingBox()
    expect(bounds?.width).toBe(1000)
    expect(bounds!.y + bounds!.height).toBeLessThanOrEqual(900)
    await expect(page.locator('.search-dialog-overlay .el-overlay-dialog')).toHaveCSS('overflow-y', 'hidden')
    expect(await region.evaluate(element => element.scrollHeight > element.clientHeight)).toBe(true)
    await region.evaluate(element => { element.scrollTop = 320 })
    expect(await region.evaluate(element => element.scrollTop)).toBeGreaterThan(0)
    await expect(pager).toBeInViewport()

    await pager.getByRole('button', { name: '下一页' }).click()
    await expect(pager.getByText('第 2 页')).toBeVisible()
    await expect(resultRows).toHaveCount(5)
    await expect(resultRows.first()).toContainText('定位样本 150')
    await expect(pager.getByRole('button', { name: '下一页' })).toBeDisabled()
    expect(cursors.at(-1)).toBe(desktopEnabled ? '171' : '151')
    expect(await region.evaluate(element => element.scrollTop)).toBe(0)

    await pager.getByRole('button', { name: '上一页' }).click()
    await expect(pager.getByText('第 1 页')).toBeVisible()
    await expect(resultRows).toHaveCount(firstSize)
    await expect(resultRows.first()).toContainText('定位样本 200')
    const networkCalls = cursors.length
    await pager.getByRole('button', { name: '下一页' }).click()
    await expect(pager.getByText('第 2 页')).toBeVisible()
    expect(cursors).toHaveLength(networkCalls)

    await page.setViewportSize({ width: 480, height: 650 })
    const narrowBounds = await panel.boundingBox()
    expect(narrowBounds!.width).toBeLessThanOrEqual(448)
    expect(narrowBounds!.y + narrowBounds!.height).toBeLessThanOrEqual(650)
    await expect(pager).toBeInViewport()
  })
}

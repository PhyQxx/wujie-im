import { expect, test, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'

test.skip(process.env.WUJIE_RUN_ISOLATED_HTTP_TESTS !== '1', 'Requires disposable MySQL, Redis and desktop feature migration')

async function signIn(page: Page, username: string) {
  await page.goto('/login')
  await page.getByPlaceholder('请输入用户名或邮箱').fill(username)
  await page.getByPlaceholder('请输入密码', { exact: true }).fill('IntegrationOnly!123')
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await expect(page).toHaveURL(/conversation/)
}

test('desktop search, private attachment and reminder work through the chat UI', async ({ page, browser, request }) => {
  const username = 'ui_desk_' + randomUUID().slice(0, 8)
  const created = await request.post('http://127.0.0.1:19083/api/auth/register',
    { data: { username, password: 'IntegrationOnly!123' } })
  expect((await created.json()).code).toBe(200)
  await signIn(page, username)
  await page.getByRole('button', { name: '传给自己', exact: true }).click()
  await expect(page.getByText('仅自己可见')).toBeVisible()
  const filename = '资料-' + randomUUID().slice(0, 8) + '.txt'
  await page.locator('.chat-panel input[type=file]').last().setInputFiles({ name: filename, mimeType: 'text/plain', buffer: Buffer.from('desktop transfer') })
  await expect(page.getByLabel('待发附件').getByText(filename)).toBeVisible()
  await expect(page.locator('.message-row')).toHaveCount(0)
  await page.getByRole('button', { name: '确认发送' }).click()
  const message = page.locator('.message-row').filter({ hasText: filename })
  await expect(message).toBeVisible()
  await expect(page.getByLabel('待发附件')).toHaveCount(0)
  const download = page.waitForEvent('download')
  await message.getByRole('button', { name: '下载' }).click()
  expect((await download).suggestedFilename()).toBe(filename)

  const device = await browser.newContext({ viewport: { width: 480, height: 850 } })
  try {
    const second = await device.newPage()
    await signIn(second, username)
    await second.locator('.chat-item').filter({ hasText: '传给自己' }).click()
    await expect(second.locator('.message-row').getByText(filename)).toBeVisible()
    await second.getByTitle('聊天资料').click()
    await expect(second.locator('.assets').getByText(filename)).toBeVisible()
    await second.getByRole('button', { name: '关闭聊天资料' }).click()
    await page.locator('.md-editor-wrap').click()
    await page.locator('.md-editor').fill('来自另一个在线设备')
    await page.locator('.md-editor').dispatchEvent('keydown', { key: 'Enter', isComposing: true })
    await expect(second.getByText('来自另一个在线设备', { exact: true })).toHaveCount(0)
    await page.getByRole('button', { name: '发送', exact: true }).click()
    await expect(second.locator('.message-row').getByText('来自另一个在线设备', { exact: true })).toBeVisible()
  } finally {
    await device.close()
  }

  await page.goto('/settings')
  await page.getByRole('button', { name: '搜索', exact: true }).click()
  const search = page.getByRole('dialog', { name: '搜索聊天' })
  await search.getByLabel('搜索关键词').fill(filename)
  await expect(search.getByRole('button', { name: new RegExp(filename) }).last()).toBeVisible()
  await search.getByLabel('搜索关键词').press('ArrowDown')
  await search.getByLabel('搜索关键词').press('Enter')
  await expect(search).toBeHidden()
  await expect(message).toBeVisible()
  await message.hover()
  await message.getByRole('button', { name: '设提醒' }).click()
  const reminders = page.getByRole('dialog', { name: '消息提醒' })
  await reminders.getByRole('button', { name: '15 分钟后', exact: true }).click()
  await reminders.getByRole('button', { name: '设定提醒' }).click()
  await expect(reminders.getByText('待提醒', { exact: true })).toBeVisible()
  await reminders.getByRole('button', { name: '完成', exact: true }).click()
  await expect(reminders.getByText('暂无消息提醒')).toBeVisible()
})


test('attachment retries after a failed upload and remains bound to its conversation', async ({ page, request }) => {
  const username = 'ui_retry_' + randomUUID().slice(0, 8)
  await request.post('http://127.0.0.1:19083/api/auth/register', { data: { username, password: 'IntegrationOnly!123' } })
  const alternate = 'ui_other_' + randomUUID().slice(0, 8)
  await request.post('http://127.0.0.1:19083/api/auth/register', { data: { username: alternate, password: 'IntegrationOnly!123' } })
  const otherLogin = await request.post('http://127.0.0.1:19083/api/auth/login', { data: { username: alternate, password: 'IntegrationOnly!123' } })
  await signIn(page, username)
  const token = await page.evaluate(() => localStorage.getItem('accessToken'))
  const other = (await otherLogin.json()).data.userId
  const alternateConversation = await request.post('http://127.0.0.1:19083/api/conversation/single', {
    headers: { Authorization: 'Bearer ' + token }, data: { otherUserId: other }
  })
  expect((await alternateConversation.json()).code).toBe(200)
  await page.reload()
  await page.getByRole('button', { name: '传给自己', exact: true }).click()
  await expect(page.getByText('仅自己可见')).toBeVisible()
  const input = page.locator('.chat-panel input[type=file]').last()
  await input.setInputFiles([
    { name: 'retry-file.txt', mimeType: 'text/plain', buffer: Buffer.from('retry me') },
    { name: 'ready-file.txt', mimeType: 'text/plain', buffer: Buffer.from('already uploaded') }
  ])
  let rejected = false
  let allowUpload: () => void = () => {}
  const release = new Promise<void>(resolve => { allowUpload = resolve })
  await page.route('**/api/desktop/attachments', async route => {
    if (route.request().postData()?.includes('retry-file.txt')) {
      if (!rejected) {
        rejected = true
        await route.abort()
        return
      }
      await release
    }
    await route.continue()
  })
  await page.getByRole('button', { name: '确认发送' }).click()
  await expect(page.getByText('上传失败，可重试')).toBeVisible()
  await expect(page.locator('.message-row')).toHaveCount(0)
  await page.getByRole('button', { name: '重试发送' }).click()
  await page.locator('.chat-item').filter({ hasText: alternate }).click()
  await expect(page.locator('.chat-target-name')).toHaveText(alternate)
  const sent = page.waitForResponse(response => response.url().endsWith('/api/message/send') && response.ok())
  allowUpload()
  await sent
  await expect(page.locator('.message-row')).toHaveCount(0)
  await page.locator('.chat-item').filter({ hasText: '传给自己' }).click()
  await expect(page.locator('.message-row').getByText('retry-file.txt')).toBeVisible()
  await expect(page.locator('.message-row').getByText('ready-file.txt')).toBeVisible()
  await expect(page.locator('.message-row')).toHaveCount(1)
})


test('forwarding combines two chat messages and opens their snapshot', async ({ page, request }) => {
  const username = 'ui_share_' + randomUUID().slice(0, 8)
  const contact = 'ui_target_' + randomUUID().slice(0, 8)
  const base = 'http://127.0.0.1:19083/api'
  const password = 'IntegrationOnly!123'
  for (const name of [username, contact]) {
    const result = await request.post(base + '/auth/register', { data: { username: name, password } })
    expect((await result.json()).code).toBe(200)
  }
  const peer = await request.post(base + '/auth/login', { data: { username: contact, password } })
  await signIn(page, username)
  const token = await page.evaluate(() => localStorage.getItem('accessToken'))
  const conversation = await request.post(base + '/conversation/single', {
    headers: { Authorization: 'Bearer ' + token }, data: { otherUserId: (await peer.json()).data.userId }
  })
  expect((await conversation.json()).code).toBe(200)
  await page.reload()
  await page.locator('.chat-item').filter({ hasText: contact }).click()
  async function send(text: string) {
    await page.locator('.md-editor-wrap').click()
    await page.locator('.md-editor').fill(text)
    await page.getByRole('button', { name: '发送', exact: true }).click()
    await expect(page.locator('.message-row').getByText(text, { exact: true })).toBeVisible()
  }
  await send('评审确认新方案')
  await send('下周开始试用')
  const one = page.locator('.message-row').filter({ hasText: '评审确认新方案' })
  const two = page.locator('.message-row').filter({ hasText: '下周开始试用' })
  await one.hover()
  await one.getByRole('button', { name: '多选', exact: true }).click()
  await two.getByRole('checkbox', { name: '选择消息' }).click()
  await page.getByRole('button', { name: '转发选中消息' }).click()
  const dialog = page.getByRole('dialog', { name: '转发选中消息' })
  await dialog.getByRole('button', { name: '传给自己' }).click()
  await dialog.getByText('合并转发', { exact: true }).click()
  await dialog.getByRole('button', { name: '确认转发' }).click()
  await expect(dialog).toBeHidden()
  await page.locator('.chat-item').filter({ hasText: '传给自己' }).click()
  await page.locator('summary').filter({ hasText: '聊天记录 · 2 条' }).click()
  await expect(page.locator('.merged-forward article')).toHaveCount(2)
  await expect(page.locator('.merged-forward').getByText('下周开始试用', { exact: true })).toBeVisible()
})

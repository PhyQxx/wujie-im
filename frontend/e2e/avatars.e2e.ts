import { expect, test, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { readFileSync } from 'node:fs'

test.skip(process.env.WUJIE_RUN_ISOLATED_AVATAR_TESTS !== '1', 'Requires a disposable backend with V10')

type Session = { userId: string; accessToken: string; refreshToken: string }
const avatarUrl = /^\/api\/upload\/avatar\/[0-9a-f-]{36}$/
const png = { name: 'avatar.png', mimeType: 'image/png',
  buffer: readFileSync(new URL('../../docs/stickers-prototype/assets/bear.png', import.meta.url)) }

async function openAs(page: Page, session: Session, path: string) {
  await page.addInitScript(value => {
    localStorage.setItem('userId', value.userId)
    localStorage.setItem('accessToken', value.accessToken)
    localStorage.setItem('refreshToken', value.refreshToken)
  }, session)
  await page.goto(path)
}

test('owners and group administrators can replace avatars without overwriting profile edits', async ({ page, browser, request }) => {
  const suffix = randomUUID().slice(0, 8)
  async function call(path: string, actor?: Session, data?: object, method = data ? 'POST' : 'GET', code = 200) {
    const headers = actor ? { Authorization: 'Bearer ' + actor.accessToken } : undefined
    const response = await request.fetch('/api' + path, { method, headers, data })
    const result = await response.json()
    expect(result.code, path + ' ' + result.msg).toBe(code)
    return result.data
  }
  async function user(label: string): Promise<Session> {
    const data = { username: 'avatar_' + label + suffix, password: 'IntegrationOnly!123' }
    await call('/auth/register', undefined, data)
    return call('/auth/login', undefined, data)
  }

  const [owner, peer] = await Promise.all([user('a'), user('b')])
  await openAs(page, owner, '/settings')
  await expect(page.getByRole('button', { name: '更换头像' })).toBeVisible()
  await page.getByPlaceholder('请输入昵称').fill('尚未保存')
  const userImage = page.locator('.avatar-circle img')
  await page.locator('input[type=file]').setInputFiles(png)
  await expect(userImage).toHaveAttribute('src', avatarUrl)
  const saved = (await userImage.getAttribute('src'))!
  await expect(page.locator('.user-avatar img')).toHaveAttribute('src', saved)
  expect((await call('/user/' + owner.userId, owner)).nickname).not.toBe('尚未保存')
  await expect(page.getByPlaceholder('请输入昵称')).toHaveValue('尚未保存')
  const response = await request.get(saved)
  expect(response.ok()).toBeTruthy()
  expect(response.headers()['content-type']).toBe('image/png')
  await expect.poll(() => userImage.evaluate((image: HTMLImageElement) =>
    image.naturalWidth > 0 && image.naturalWidth === image.naturalHeight)).toBe(true)
  expect((await request.post('/api/upload/avatar', { multipart: { file: png } })).status()).toBe(401)
  await page.locator('input[type=file]').setInputFiles({ ...png, buffer: Buffer.from('fake image') })
  await expect(page.getByText('头像仅支持 PNG、JPEG 或 WebP')).toBeVisible()
  await expect(userImage).toHaveAttribute('src', saved)
  await page.reload()
  await expect(userImage).toHaveAttribute('src', saved)

  const groupName = '头像群 ' + suffix
  await call('/group/create', owner, { name: groupName, type: 'PUBLIC' })
  // The group result is encrypted. Find the new group ID through the group detail link.
  await page.goto('/contacts')
  await page.getByRole('button', { name: '群组', exact: true }).click()
  await page.locator('.contact-item').filter({ hasText: groupName }).click()
  await page.getByRole('button', { name: '群详情' }).click()
  await expect(page).toHaveURL(/\/group\/\d+$/)
  const groupPath = new URL(page.url()).pathname
  const groupId = Number(groupPath.split('/').at(-1))
  const groupUpdatePath = '/group/update/' + groupId + '?operatorId=' + owner.userId
  await call('/group/invite/' + groupId + '?inviterId=' + owner.userId, owner, { userIds: [Number(peer.userId)] })
  await call(groupUpdatePath, peer, { avatar: saved }, 'PUT', 403)
  await page.locator('input[type=file]').setInputFiles(png)
  const groupImage = page.locator('.info-avatar img')
  await expect(groupImage).toHaveAttribute('src', avatarUrl)
  const groupAvatar = await groupImage.getAttribute('src')

  const context = await browser.newContext()
  try {
    const member = await context.newPage()
    await openAs(member, peer, groupPath)
    await expect(member.locator('.info-avatar img')).toHaveAttribute('src', groupAvatar!)
    await expect(member.getByRole('button', { name: '更换头像' })).toHaveCount(0)
    await call('/group/admin/' + groupId + '/' + peer.userId + '?isAdmin=true&operatorId=' + owner.userId, owner, {}, 'PUT')
    await member.reload()
    await expect(member.getByRole('button', { name: '更换头像' })).toBeVisible()
    await member.locator('input[type=file]').setInputFiles(png)
    await expect(member.locator('.info-avatar img')).toHaveAttribute('src', avatarUrl)
    await expect(member.locator('.info-avatar img')).not.toHaveAttribute('src', groupAvatar!)

    const name = '头像频道 ' + suffix
    const channel = await call('/channel', owner, { name, type: 'PUBLIC', description: '已保存简介' })
    await call('/channel/' + channel.id + '/join', peer, {})
    await call('/channel/' + channel.id, peer, { avatar: saved }, 'PUT', 403)
    await call('/channel/' + channel.id + '/admin', owner, { userId: peer.userId, isAdmin: true })
    await call('/channel/' + channel.id, peer, { avatar: saved }, 'PUT', 403)
    await member.goto('/channels')
    await member.locator('.channel-item').filter({ hasText: name }).click()
    await member.getByRole('button', { name: '频道设置' }).click()
    await expect(member.getByRole('dialog').getByRole('button', { name: '更换头像' })).toHaveCount(0)
    await member.keyboard.press('Escape')

    await page.goto('/channels')
    const item = page.locator('.channel-item').filter({ hasText: name })
    await item.click()
    await page.getByRole('button', { name: '频道设置' }).click()
    const settings = page.getByRole('dialog')
    await settings.locator('textarea').first().fill('尚未保存的频道简介')
    await settings.locator('input[type=file]').setInputFiles(png)
    await expect(item.locator('img')).toHaveAttribute('src', avatarUrl)
    const channelAvatar = await item.locator('img').getAttribute('src')
    await expect(member.locator('.channel-header-avatar img')).toHaveAttribute('src', channelAvatar!)
    expect((await call('/channel/' + channel.id, owner)).description).toBe('已保存简介')
    await expect(settings.locator('textarea').first()).toHaveValue('尚未保存的频道简介')
  } finally {
    await context.close()
  }
})

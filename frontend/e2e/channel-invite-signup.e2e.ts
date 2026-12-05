import { expect, test, type APIRequestContext } from '@playwright/test'
import { randomUUID } from 'node:crypto'

const baseURL = process.env.WUJIE_E2E_FRONTEND_URL || 'http://127.0.0.1:3001'
test.use({ baseURL })
test.skip(process.env.WUJIE_RUN_ISOLATED_CHANNEL_SIGNUP_TESTS !== '1', 'Requires a disposable MySQL and Redis backend')

const password = 'IntegrationOnly!123'
type Session = { accessToken: string; refreshToken: string; userId: string; username: string }

async function createAccount(request: APIRequestContext) {
  expect(['localhost', '127.0.0.1']).toContain(new URL(baseURL).hostname)
  const response = await request.post('/api/auth/register', { data: { username: `channel_test_${randomUUID()}`, password } })
  const result = await response.json()
  expect(result.code, result.msg).toBe(200)
  return result.data as Session
}

async function createChannel(request: APIRequestContext, owner: Session) {
  const name = `邀请验收 ${randomUUID().slice(0, 8)}`
  const response = await request.post('/api/channel', {
    data: { name, type: 'PRIVATE' },
    headers: { Authorization: `Bearer ${owner.accessToken}` },
  })
  const result = await response.json()
  expect(result.code, result.msg).toBe(200)
  return { name, id: String(result.data.id), code: String(result.data.inviteCode) }
}

test('opens the invited channel after a lost signup response and keeps the account after setup', async ({ page, request }) => {
  const owner = await createAccount(request)
  const channel = await createChannel(request, owner)
  const signupEndpoint = '/api/auth/channel-signup'
  let signupData: { code: string; signupKey: string } | undefined
  let firstSession: Session | undefined
  await page.route(`**${signupEndpoint}`, async route => {
    if (!signupData) {
      signupData = route.request().postDataJSON()
      const response = await route.fetch()
      const result = await response.json()
      expect(result.code, result.msg).toBe(200)
      firstSession = result.data
      await route.abort()
    } else {
      expect(route.request().postDataJSON()).toEqual(signupData)
      await route.continue()
    }
  })

  await page.setViewportSize({ width: 420, height: 860 })
  await page.goto(`/channel/join/${channel.code}`)
  await expect(page.getByRole('heading', { name: channel.name })).toBeVisible()
  expect(signupData).toBeUndefined()
  await page.getByRole('button', { name: '以访客身份加入' }).click()
  await page.getByRole('button', { name: '重试' }).click()
  await expect(page).toHaveURL(`/channels?channel=${channel.id}`)
  await expect(page.locator('.channel-header-name')).toContainText(channel.name)
  const userId = await page.evaluate(() => localStorage.getItem('userId'))
  expect(userId).toBe(firstSession?.userId)
  const guestLogin = await request.post('/api/auth/login', {
    data: { username: firstSession?.username, password },
  })
  expect((await guestLogin.json()).code).toBe(401)

  await page.reload()
  await expect(page.locator('.channel-header-name')).toContainText(channel.name)
  await expect(page.getByRole('link', { name: '完善账号' })).toBeVisible()
  await page.setViewportSize({ width: 1280, height: 900 })
  await page.getByRole('link', { name: '完善账号' }).click()
  const email = `channel-${randomUUID()}@example.com`
  await page.getByLabel('邮箱', { exact: true }).fill(email)
  await page.getByLabel('新密码', { exact: true }).fill(password)
  await page.getByLabel('确认新密码', { exact: true }).fill(password)
  await page.getByRole('button', { name: '保存账号信息' }).click()
  await expect(page.getByText('账号信息已保存')).toBeVisible()
  await expect(page.getByRole('button', { name: '保存账号信息' })).toHaveCount(0)

  const replay = await request.post(signupEndpoint, { data: signupData })
  expect((await replay.json()).code).toBe(403)
  const login = await request.post('/api/auth/login', { data: { username: email, password } })
  const result = await login.json()
  expect(result.code, result.msg).toBe(200)
  expect(result.data.userId).toBe(userId)

  const memberList = await request.get(`/api/channel/${channel.id}/members`, {
    headers: { Authorization: `Bearer ${result.data.accessToken}` },
  })
  const members = await memberList.json()
  expect(members.code, members.msg).toBe(200)
  expect(members.data).toHaveLength(2)
})

test('joins with the existing account when already signed in', async ({ page, request }) => {
  const owner = await createAccount(request)
  const member = await createAccount(request)
  const channel = await createChannel(request, owner)
  await page.addInitScript(({ accessToken, refreshToken, userId }) => {
    localStorage.setItem('accessToken', accessToken)
    localStorage.setItem('refreshToken', refreshToken)
    localStorage.setItem('userId', userId)
  }, member)

  await page.goto(`/channel/join/${channel.code}`)
  await expect(page.getByRole('heading', { name: channel.name })).toBeVisible()
  await page.getByRole('button', { name: '加入频道' }).click()
  await expect(page).toHaveURL(`/channels?channel=${channel.id}`)
  await expect(page.locator('.channel-header-name')).toContainText(channel.name)
  expect(await page.evaluate(() => localStorage.getItem('userId'))).toBe(member.userId)
  await expect(page.getByRole('link', { name: '完善账号' })).toHaveCount(0)
})

test('shows an invalidated invitation without starting a session', async ({ page, request }) => {
  const owner = await createAccount(request)
  const channel = await createChannel(request, owner)
  const rotate = await request.post(`/api/channel/${channel.id}/invite/regenerate`, {
    headers: { Authorization: `Bearer ${owner.accessToken}` },
  })
  expect((await rotate.json()).code).toBe(200)

  await page.goto(`/channel/join/${channel.code}`)
  await expect(page.getByRole('heading', { name: '邀请链接无效' })).toBeVisible()
  expect(await page.evaluate(() => localStorage.getItem('accessToken'))).toBeNull()
})

import { expect, test, type APIRequestContext, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'

test.use({ baseURL: process.env.WUJIE_E2E_FRONTEND_URL || 'http://localhost:3001' })
test.skip(process.env.WUJIE_RUN_ISOLATED_CHANNEL_ADMIN_TESTS !== '1', 'Requires a disposable V9 backend and an administrator fixture')

type Session = { accessToken: string; refreshToken: string; userId: string }

async function call<T>(request: APIRequestContext, path: string, actor?: Session, body?: object): Promise<T> {
  const headers = actor ? { Authorization: `Bearer ${actor.accessToken}` } : undefined
  const response = body ? await request.post(`/api${path}`, { data: body, headers })
    : await request.get(`/api${path}`, { headers })
  const result = await response.json()
  expect(result.code, `${path} ${result.msg}`).toBe(200)
  return result.data
}

async function installSession(page: Page, session: Session, admin = false) {
  await page.addInitScript(({ session: value, admin: allowed }) => {
    localStorage.setItem('accessToken', value.accessToken)
    localStorage.setItem('refreshToken', value.refreshToken)
    localStorage.setItem('userId', String(value.userId))
    localStorage.setItem('isAdmin', String(allowed))
  }, { session, admin })
}

test('platform channel management updates member access and the notification inbox in real time', async ({ browser, request, page }) => {
  test.setTimeout(60000)
  const frontend = new URL(process.env.WUJIE_E2E_FRONTEND_URL || 'http://localhost:3001')
  expect(['localhost', '127.0.0.1']).toContain(frontend.hostname)
  const suffix = randomUUID().slice(0, 8)
  const password = 'IntegrationOnly!123'
  const admin = await call<Session>(request, '/auth/login', undefined, {
    username: process.env.WUJIE_CHANNEL_ADMIN_USER || 'channel_admin_verify',
    password: process.env.WUJIE_CHANNEL_ADMIN_PASSWORD || password,
  })
  async function createUser(label: string) {
    const credentials = { username: `ui_ca_${label}${suffix}`, password }
    await call(request, '/auth/register', undefined, credentials)
    return call<Session>(request, '/auth/login', undefined, credentials)
  }
  const [owner, member] = await Promise.all([createUser('owner'), createUser('member')])
  const name = `后台频道验收 ${suffix}`
  const channel = await call<{ id: number; inviteCode: string }>(request, '/channel', owner, {
    name, type: 'PRIVATE', description: '私密简介不可显示',
  })
  const timed = await call<{ code: string }>(request, `/channel/${channel.id}/invites`, owner, {
    expiresAt: new Date(Date.now() + 60 * 60_000).toISOString()
  })
  const signupData = { code: timed.code, signupKey: randomUUID().replaceAll('-', '').repeat(2) }
  const invitePreview = `/channel/invite/${timed.code}/preview`
  await call(request, `/channel/join/invite/${channel.inviteCode}`, member, {})
  const memberships = await call<{ id: number; conversationId: number }[]>(request, '/channel/list', member)
  const conversationId = memberships.find(row => row.id === channel.id)!.conversationId

  const peer = await browser.newContext({ baseURL: frontend.href })
  try {
    const memberPage = await peer.newPage()
    await installSession(memberPage, member)
    const connected = memberPage.waitForEvent('websocket', socket => new URL(socket.url()).pathname === '/ws')
      .then(socket => socket.waitForEvent('framereceived', {
        predicate: ({ payload }) => {
          const frame = JSON.parse(payload.toString())
          return frame.type === 'auth' && frame.data?.code === 200
        },
      }))
    await memberPage.goto('/channels')
    await connected
    const channelItem = memberPage.locator('.channel-item').filter({ hasText: name })
    await channelItem.click()
    await memberPage.getByRole('tab', { name: /^讨论/ }).click()
    const composer = memberPage.getByPlaceholder('参与讨论，@ 成员或引用回复…')
    await expect(composer).toBeVisible()

    await installSession(page, admin, true)
    await page.goto('/admin/users')
    await expect(page.getByRole('heading', { name: '用户与社群' })).toBeVisible()
    for (const [label, path] of [['注册与邀请', 'registrations'], ['群组管理', 'groups'], ['用户管理', 'users']]) {
      await page.getByRole('tab', { name: label }).click()
      await expect(page).toHaveURL(new RegExp(`/admin/${path}$`))
    }
    await page.getByRole('tab', { name: '频道管理' }).click()
    await page.getByRole('textbox', { name: '频道 ID', exact: true }).fill(String(channel.id))
    await page.getByRole('button', { name: '查询', exact: true }).click()
    await page.getByRole('row').filter({ hasText: name }).getByRole('button', { name: '查看' }).click()
    const detail = page.getByRole('dialog', { name: '频道详情' })
    await expect(detail.getByText(name, { exact: true })).toBeVisible()
    await expect(detail.getByText('私密简介不可显示')).toHaveCount(0)
    await page.reload()
    await expect(detail.getByText(name, { exact: true })).toBeVisible()

    async function administer(action: string, publicText: string, dissolve = false) {
      await detail.getByRole('button', { name: action, exact: true }).click()
      const confirmation = page.getByRole('dialog', { name: action, exact: true })
      const submit = confirmation.getByRole('button', { name: '确认处置' })
      await confirmation.getByRole('textbox', { name: '内部处置原因' }).fill(`仅审计 ${suffix}`)
      await confirmation.getByRole('textbox', { name: '对外说明', exact: true }).fill(publicText)
      if (dissolve) {
        await expect(submit).toBeDisabled()
        await confirmation.getByRole('textbox', { name: '确认频道 ID' }).fill(String(channel.id))
      }
      await submit.click()
      await expect(confirmation).toBeHidden()
    }

    await administer('暂停频道', `频道暂时暂停 ${suffix}`)
    const pausedInvite = await request.get(`/api${invitePreview}`)
    expect(await pausedInvite.json()).toMatchObject({ code: 403, msg: '频道已暂停' })
    const pausedJoin = await request.post('/api/auth/channel-signup', { data: signupData })
    expect(await pausedJoin.json()).toMatchObject({ code: 403, msg: '频道已暂停' })
    await expect(memberPage.getByText('频道已暂停，仍可查看历史消息。')).toBeVisible()
    await expect(composer).toHaveCount(0)
    const denial = await memberPage.evaluate(({ conversationId: id, token }) => new Promise<string>((resolve, reject) => {
      const socket = new WebSocket(`${location.protocol === 'https:' ? 'wss:' : 'ws:'}//${location.host}/ws`)
      const deadline = setTimeout(() => { socket.close(); reject(new Error('频道 WS 拦截超时')) }, 5000)
      socket.onopen = () => socket.send(JSON.stringify({ type: 'auth', token }))
      socket.onmessage = ({ data }) => {
        const frame = JSON.parse(data)
        if (frame.type === 'auth' && frame.data.code === 200) {
          socket.send(JSON.stringify({ type: 'send_message', conversationId: id, stream: 'DISCUSSION', content: '暂停期间发送' }))
        }
        if (frame.type === 'error') {
          clearTimeout(deadline)
          socket.close()
          resolve(frame.data.reason)
        }
      }
    }), { conversationId, token: member.refreshToken })
    expect(denial).toBe('CHANNEL_SUSPENDED')
    await administer('恢复频道', `频道已经恢复 ${suffix}`)
    await expect(composer).toBeVisible()
    await call(request, invitePreview)
    await call(request, '/auth/channel-signup', undefined, signupData)
    await administer('强制解散', `频道治理已完成 ${suffix}`, true)
    const dissolvedInvite = await request.get(`/api${invitePreview}`)
    expect(await dissolvedInvite.json()).toMatchObject({ code: 404, msg: '邀请链接无效' })
    const dissolvedRetry = await request.post('/api/auth/channel-signup', { data: signupData })
    expect(await dissolvedRetry.json()).toMatchObject({ code: 404, msg: '邀请链接无效' })
    await expect(channelItem).toHaveCount(0)
    await expect(detail.getByText('已解散', { exact: true })).toBeVisible()
    await expect(detail.getByRole('button', { name: '恢复频道' })).toHaveCount(0)

    await memberPage.getByRole('link', { name: '公告消息' }).click()
    await memberPage.getByRole('tab', { name: /消息通知/ }).click()
    const notice = memberPage.getByRole('button', { name: new RegExp(`频道治理已完成 ${suffix}`) })
    await notice.click()
    const noticeDetail = memberPage.getByRole('dialog', { name: `频道「${name}」已解散` })
    await expect(noticeDetail.getByText(`频道治理已完成 ${suffix}`)).toBeVisible()
    await expect(noticeDetail.getByText(`仅审计 ${suffix}`)).toHaveCount(0)
    await expect(noticeDetail.getByRole('link')).toHaveCount(0)

    await page.goto('/admin/audit')
    await page.getByText('频道处置', { exact: true }).click()
    const audit = page.getByRole('region', { name: '频道处置日志' })
    await audit.getByRole('textbox', { name: '筛选频道 ID' }).fill(String(channel.id))
    await audit.getByRole('button', { name: '查询', exact: true }).click()
    const entry = audit.getByRole('row').filter({ hasText: `频道治理已完成 ${suffix}` })
    await expect(entry.getByText(`仅审计 ${suffix}`)).toBeVisible()
    await entry.getByRole('link', { name: String(channel.id), exact: true }).click()
    await expect(detail.getByText('已解散', { exact: true })).toBeVisible()
  } finally {
    await peer.close()
  }
})

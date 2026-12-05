import { expect, test, type APIRequestContext, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { decrypt } from '../src/utils/crypto'

const baseURL = process.env.WUJIE_E2E_FRONTEND_URL || 'http://127.0.0.1:3002'
test.use({ baseURL })
test.skip(process.env.WUJIE_RUN_ISOLATED_CHANNEL_EVOLUTION_TESTS !== '1', 'Requires a disposable MySQL and Redis backend')

type Session = { accessToken: string; refreshToken: string; userId: string }
type Channel = { id: number; inviteCode: string; name: string }
type Membership = { id: number; conversationId: number; unreadCount: number; discussionUnread: number; pinned?: boolean; muted?: boolean; pinnedMessageId?: number }
type Result<T> = { code: number; msg: string; data: T }

async function api<T>(request: APIRequestContext, path: string, user?: Session, data?: object, method = data ? 'POST' : 'GET') {
  expect(['localhost', '127.0.0.1']).toContain(new URL(baseURL).hostname)
  const response = await request.fetch('/api' + path, {
    method, data, headers: user ? { Authorization: `Bearer ${user.accessToken}` } : undefined
  })
  const result = await response.json()
  if (path.startsWith('/message/') && typeof result.data === 'string') result.data = JSON.parse(decrypt(result.data))
  return result as Result<T>
}

async function ok<T>(request: APIRequestContext, path: string, user?: Session, data?: object, method?: string) {
  const result = await api<T>(request, path, user, data, method)
  expect(result.code, `${path} ${result.msg}`).toBe(200)
  return result.data
}

function account(request: APIRequestContext) {
  return ok<Session>(request, '/auth/register', undefined, {
    username: `channel_evolution_${randomUUID()}`, password: 'IntegrationOnly!123'
  })
}

function membership(request: APIRequestContext, user: Session, id: number) {
  return ok<Membership[]>(request, '/channel/list', user).then(rows => rows.find(row => row.id === id)!)
}

function install(page: Page, user: Session) {
  return page.addInitScript(session => {
    localStorage.setItem('accessToken', session.accessToken)
    localStorage.setItem('refreshToken', session.refreshToken)
    localStorage.setItem('userId', String(session.userId))
  }, user)
}

test('finds old broadcasts and discussions without marking either stream as read', async ({ request, page }) => {
  const [owner, member] = await Promise.all([account(request), account(request)])
  const channel = await ok<Channel>(request, '/channel', owner, { name: '搜索验收', type: 'PRIVATE' })
  await ok(request, '/channel/join/invite/' + channel.inviteCode, member, {})
  const { conversationId } = await membership(request, owner, channel.id)
  const needle = randomUUID()
  const filename = needle + '.txt'
  const upload = await request.post('/api/desktop/attachments', {
    headers: { Authorization: `Bearer ${owner.accessToken}` },
    multipart: { conversationId, uploadRequestId: randomUUID(), image: false,
      file: { name: filename, mimeType: 'text/plain', buffer: Buffer.from('频道历史附件') } }
  })
  const attachment = await upload.json()
  expect(attachment.code, attachment.msg).toBe(200)
  const uploadId = attachment.data.attachmentId
  const file = await ok<{ id: number }>(request, '/message/send', owner, {
    conversationId, stream: 'BROADCAST', contentType: 'FILE', content: filename, attachmentIds: [uploadId]
  })
  const broadcast = await ok<{ id: number }>(request, '/message/send', owner,
    { conversationId, stream: 'BROADCAST', content: `广播 ${needle}` })
  const discussion = await ok<{ id: number }>(request, '/message/send', owner,
    { conversationId, stream: 'DISCUSSION', content: `讨论 ${needle}` })
  await expect.poll(async () => (await membership(request, member, channel.id)).unreadCount).toBeGreaterThan(0)
  const before = await membership(request, member, channel.id)
  expect(before.discussionUnread).toBe(1)

  await install(page, member)
  await page.goto(`/channels?channel=${channel.id}&message=${broadcast.id}`)
  await expect(page.locator('.channel-history .anchor')).toContainText(`广播 ${needle}`)
  await expect(page.getByRole('tab', { name: '广播' })).toHaveAttribute('aria-selected', 'true')
  await page.getByRole('button', { name: '搜索频道消息' }).click()
  const dialog = page.getByRole('dialog', { name: '搜索频道消息' })
  await dialog.getByRole('textbox', { name: '搜索关键词' }).fill(needle)
  await dialog.getByRole('button', { name: '搜索', exact: true }).click()
  await dialog.getByRole('button', { name: new RegExp(`讨论 ${needle}`) }).click()
  await expect(page).toHaveURL(new RegExp(`message=${discussion.id}$`))
  await expect(page.locator('.channel-history .anchor')).toContainText(`讨论 ${needle}`)
  await expect(page.getByRole('tab', { name: /^讨论/ })).toHaveAttribute('aria-selected', 'true')
  expect(await membership(request, member, channel.id)).toMatchObject({
    unreadCount: before.unreadCount, discussionUnread: before.discussionUnread
  })

  const foundFile = await ok<{ items: { messageId: string; channelId: string; attachmentId: string }[] }>(
    request, '/desktop/search?category=ASSET&q=' + filename, member)
  expect(foundFile.items).toContainEqual(expect.objectContaining({
    messageId: String(file.id), channelId: String(channel.id), attachmentId: String(uploadId)
  }))
  const download = `/api/desktop/attachments/${before.conversationId}/${file.id}/${uploadId}`
  const headers = { Authorization: `Bearer ${member.accessToken}` }
  expect(await (await request.get(download, { headers })).text()).toBe('频道历史附件')
  await ok(request, `/conversation/${before.conversationId}/visibility?visibility=DELETED`, member, undefined, 'PUT')
  await expect(page.getByText('消息不可查看', { exact: true })).toBeVisible()
  expect((await api(request, `/channel/${channel.id}/context/${discussion.id}`, member)).code).toBe(403)
  expect((await request.get(download, { headers })).headers()['content-type']).toContain('json')

  await ok(request, `/channel/${channel.id}/member/${member.userId}`, owner, undefined, 'DELETE')
  await page.reload()
  await expect(page.getByText('频道不可访问', { exact: true })).toBeVisible()
  expect((await api(request, `/channel/${channel.id}/context/${discussion.id}`, member)).code).not.toBe(200)
  const after = await ok<{ items: { channelId: string }[] }>(request,
    '/desktop/search?category=MESSAGE&q=' + needle, member)
  expect(after.items).toHaveLength(0)
})

test('keeps subscriptions private, clears a recalled pin and locates a muted mention', async ({ request, page }) => {
  const [owner, member] = await Promise.all([account(request), account(request)])
  const channel = await ok<Channel>(request, '/channel', owner, { name: '订阅验收', type: 'PUBLIC' })
  await ok(request, `/channel/${channel.id}/join`, member, {})
  const { conversationId } = await membership(request, owner, channel.id)
  const { id } = await ok<{ id: number }>(request, '/message/send', owner, { conversationId, stream: 'BROADCAST', content: '用于置顶的广播' })
  expect((await api(request, `/channel/${channel.id}/pin`, member, { messageId: id }, 'PUT')).code).toBe(403)
  await ok(request, `/channel/${channel.id}/pin`, owner, { messageId: id }, 'PUT')
  await ok(request, `/channel/${channel.id}/preferences`, member, { pinned: true, muted: true }, 'PATCH')
  expect(await membership(request, owner, channel.id)).toMatchObject({ pinned: false, muted: false, pinnedMessageId: id })
  expect(await membership(request, member, channel.id)).toMatchObject({ pinned: true, muted: true, pinnedMessageId: id })
  const members = await ok<Record<string, unknown>[]>(request, `/channel/${channel.id}/members`, owner)
  for (const row of members) {
    expect(row).not.toHaveProperty('muted')
    expect(row).not.toHaveProperty('pinned')
  }
  const discussion = await ok<{ id: number }>(request, '/message/send', owner, {
    conversationId, stream: 'DISCUSSION', content: '给静音频道成员的提及', meta: JSON.stringify({ atUserIds: [Number(member.userId)] })
  })
  const mentions = await ok<{ channelId: string; messageId: string }[]>(request, '/desktop/mentions', member)
  expect(mentions).toContainEqual(expect.objectContaining({ channelId: String(channel.id), messageId: String(discussion.id) }))
  await ok(request, `/message/recall/${id}?userId=${owner.userId}`, owner, undefined, 'PUT')
  expect((await membership(request, member, channel.id)).pinnedMessageId).toBeNull()
  expect((await api(request, `/channel/${channel.id}/context/${id}`, member)).code).toBe(403)

  await install(page, member)
  await page.goto('/channels')
  const sidebar = page.locator('.channel-item').filter({ hasText: channel.name })
  await expect(sidebar.getByLabel('已静音')).toBeVisible()
  await page.getByRole('button', { name: '提及我' }).click()
  await page.getByRole('dialog', { name: '提及我' }).getByRole('button', { name: '查看原消息' }).click()
  await expect(page.locator('.channel-history .anchor')).toContainText('给静音频道成员的提及')
})

test('paginates same-sized public channels by category and opens membership from the square', async ({ request, page }) => {
  const owner = await account(request)
  const keyword = randomUUID()
  const publicIds: number[] = []
  for (let index = 0; index < 32; index++) {
    const channel = await ok<Channel>(request, '/channel', owner,
      { name: `目录验收 ${index}`, description: keyword, type: 'PUBLIC', category: 'TECH' })
    publicIds.push(channel.id)
  }
  await ok(request, '/channel', owner, { name: '私密目录验收', description: keyword, type: 'PRIVATE', category: 'TECH' })
  await ok(request, '/channel', owner, { name: '其他目录验收', description: keyword, type: 'PUBLIC', category: 'OTHER' })
  const query = '/channel/directory?category=TECH&keyword=' + keyword
  type Directory = { items: { id: number }[]; nextCursor: string | null }
  const first = await ok<Directory>(request, query, owner)
  expect(first.items).toHaveLength(30)
  const second = await ok<Directory>(request, query + '&cursor=' + first.nextCursor, owner)
  expect([...first.items, ...second.items].map(row => row.id)).toEqual(publicIds.reverse())
  expect(second.nextCursor).toBeNull()

  await install(page, owner)
  await page.goto('/channel/square')
  await page.getByRole('textbox', { name: '搜索公开频道' }).fill(keyword)
  await page.getByRole('textbox', { name: '搜索公开频道' }).press('Enter')
  await page.locator('.square-card').filter({ hasText: '目录验收 31' }).getByRole('button', { name: '打开频道' }).click()
  await expect(page.locator('.channel-header-name')).toContainText('目录验收 31')
})

test('persists application results and sends one approval notice after concurrent decisions', async ({ request, page }) => {
  const [owner, reviewer, applicant, second] = await Promise.all([account(request), account(request), account(request), account(request)])
  const channel = await ok<Channel>(request, '/channel', owner, { name: `审批验收 ${randomUUID().slice(0, 8)}`, type: 'PUBLIC', needAudit: 1 })
  await ok(request, '/channel/join/invite/' + channel.inviteCode, reviewer, {})
  await ok(request, `/channel/${channel.id}/admin`, owner, { userId: reviewer.userId, isAdmin: true })
  await install(page, applicant)
  await page.goto('/channel/square')
  await page.locator('.square-card').filter({ hasText: channel.name }).getByRole('button', { name: '申请加入' }).click()
  await page.getByLabel('申请理由（选填）').fill('验收理由')
  await page.getByRole('button', { name: '提交申请' }).click()
  await expect(page.getByText('待审批', { exact: true })).toBeVisible()
  const requests = await ok<{ id: number; reason: string }[]>(request, `/channel/${channel.id}/joinRequests`, owner)
  expect(requests).toHaveLength(1)
  expect(requests[0].reason).toBe('验收理由')
  const approve = `/channel/joinRequest/${requests[0].id}/handle?action=AGREE`
  const outcomes = await Promise.all([api(request, approve, owner, {}), api(request, approve, reviewer, {})])
  expect(outcomes.filter(row => row.code === 200)).toHaveLength(1)
  const notices = await ok<{ type: string; sourceId: number }[]>(request, `/notification/unread/${applicant.userId}`, applicant)
  expect(notices.filter(row => row.type === 'CHANNEL_JOIN_AGREED')).toHaveLength(1)
  await page.reload()
  await page.getByRole('button', { name: '我的频道申请' }).click()
  await expect(page.getByRole('dialog', { name: '我的频道申请' }).getByText('已通过', { exact: true })).toBeVisible()
  await ok(request, `/channel/${channel.id}/join`, second, {})
  await ok(request, '/channel/join/invite/' + channel.inviteCode, second, {})
  const results = await ok<{ items: { status: string; joined: boolean }[] }>(request, '/channel/applications', second)
  expect(results.items).toMatchObject([{ status: 'INVITED', joined: true }])

  const closed = await ok<Channel>(request, '/channel', owner, { name: '终止审批验收', type: 'PUBLIC', needAudit: 1 })
  await ok(request, `/channel/${closed.id}/join`, applicant, {})
  await ok(request, `/channel/${closed.id}`, owner, undefined, 'DELETE')
  const history = await ok<{ items: { status: string; channelName: string | null; joined: boolean }[] }>(request, '/channel/applications', applicant)
  expect(history.items[0]).toMatchObject({ status: 'CANCELLED', channelName: null, joined: false })
})

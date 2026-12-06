import { expect, test, type APIRequestContext, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { decrypt } from '../src/utils/crypto'

const baseURL = process.env.WUJIE_E2E_FRONTEND_URL || 'http://127.0.0.1:3002'
test.use({ baseURL })
test.skip(process.env.WUJIE_RUN_ISOLATED_CHANNEL_EVOLUTION_TESTS !== '1', 'Requires a disposable MySQL and Redis backend')

type Session = { accessToken: string; refreshToken: string; userId: string }
type Channel = { id: number; inviteCode: string; name: string }
type Invite = { id: number; code: string; note: string | null; status: string; usedCount: number; expiresAt: string | null; maxUses: number | null }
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

function account(request: APIRequestContext, nickname?: string) {
  return ok<Session>(request, '/auth/register', undefined, {
    username: `channel_evolution_${randomUUID()}`, password: 'IntegrationOnly!123', nickname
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

test('notifies an unmuted channel broadcast when the channels page is opened directly', async ({ request, page }) => {
  const [owner, member] = await Promise.all([account(request), account(request)])
  const channel = await ok<Channel>(request, '/channel', owner, { name: '广播提示验收', type: 'PRIVATE' })
  await ok(request, '/channel/join/invite/' + channel.inviteCode, member, {})
  const { conversationId } = await membership(request, owner, channel.id)
  // 偏好只保存在服务端、本地没有缓存：对应换浏览器或换设备后直接进入频道页
  await ok(request, '/user/preferences', member, { message: true, sound: false, desktop: true }, 'PUT')
  await install(page, member)
  // 每次加载都先清掉本地偏好缓存：偏好同步发生在连接鉴权之后，等它回来也等于等到连接可用
  await page.addInitScript(userId => {
    localStorage.removeItem(`im:preferences:${userId}`)
    const created: { body: string }[] = []
    ;(window as any).__notices = created
    ;(window as any).Notification = class {
      static permission = 'granted'
      constructor(_title: string, options: NotificationOptions) { created.push({ body: options.body || '' }) }
    }
  }, member.userId)
  const notices = () => page.evaluate(() => (window as any).__notices as { body: string }[])
  const broadcast = (content: string) =>
    ok<{ id: number }>(request, '/message/send', owner, { conversationId, stream: 'BROADCAST', content })
  const openChannel = async () => {
    await expect(page.locator('.channel-header-name')).toContainText(channel.name)
    await expect.poll(() => page.evaluate(userId => localStorage.getItem(`im:preferences:${userId}`), member.userId))
      .toContain('"desktop":true')
  }

  await page.goto(`/channels?channel=${channel.id}`)
  await openChannel()
  await broadcast('直达频道页的广播')
  await expect.poll(notices).toEqual([{ body: '直达频道页的广播' }])

  await ok(request, `/channel/${channel.id}/preferences`, member, { muted: true }, 'PATCH')
  await page.reload()
  await openChannel()
  await broadcast('静音后的广播')
  await expect(page.getByText('静音后的广播', { exact: true })).toBeVisible()
  expect(await notices()).toEqual([])

  await ok(request, `/channel/${channel.id}/preferences`, member, { muted: false }, 'PATCH')
  await page.reload()
  await openChannel()
  // 先进消息页再回频道页：两个 store 的监听都在，提示仍只发一次
  await page.locator('.sidebar-nav').getByRole('link', { name: '消息', exact: true }).click()
  await page.locator('.sidebar-nav').getByRole('link', { name: '频道', exact: true }).click()
  await page.locator('.channel-item').filter({ hasText: channel.name }).click()
  await openChannel()
  await broadcast('先进消息页再回频道页的广播')
  await expect.poll(notices).toEqual([{ body: '先进消息页再回频道页的广播' }])
})

test.describe('BUG-9 / AC-21 invitation broadcast before preferences', () => {
  const scenarios = [
    { name: 'both enabled', message: true, desktop: true, sound: true, muted: false },
    { name: 'desktop only', message: true, desktop: true, sound: false, muted: false },
    { name: 'sound only', message: true, desktop: false, sound: true, muted: false },
    { name: 'global notifications off', message: false, desktop: true, sound: true, muted: false },
    { name: 'channel muted', message: true, desktop: true, sound: true, muted: true }
  ]

  for (const { name, muted, ...preferences } of scenarios) {
    test(name, async ({ request, page }, testInfo) => {
      const [owner, member] = await Promise.all([account(request, '广播发布者'), account(request, '广播接收者')])
      const channel = await ok<Channel>(request, '/channel', owner, { name: '首条广播验收', type: 'PRIVATE' })
      await ok(request, '/user/preferences', member, preferences, 'PUT')
      const { conversationId } = await membership(request, owner, channel.id)
      await install(page, member)
      await page.addInitScript(() => {
        const observed = { desktop: [] as string[], sound: 0 }
        Object.assign(window, {
          observedNotifications: observed,
          Notification: class {
            static permission = 'granted'
            constructor(_title: string, options: NotificationOptions) { observed.desktop.push(options.body || '') }
          },
          AudioContext: class {
            currentTime = 0
            state = 'running'
            createOscillator() {
              return { frequency: { value: 0 }, connect() {}, stop() {}, start() { observed.sound++ } }
            }
            createGain() {
              return { gain: { setValueAtTime() {}, exponentialRampToValueAtTime() {} }, connect() {} }
            }
          }
        })
      })
      const observed = () => page.evaluate(() =>
        (window as Window & { observedNotifications?: { desktop: string[]; sound: number } }).observedNotifications!)
      const cachedPreferences = () => page.evaluate(id => {
        const raw = localStorage.getItem(`im:preferences:${id}`)
        return raw ? JSON.parse(raw) : null
      }, member.userId)
      const expected = (contents: string[]) => ({
        desktop: preferences.message && preferences.desktop && !muted ? contents : [],
        sound: preferences.message && preferences.sound && !muted ? contents.length : 0
      })
      const broadcast = (content: string) =>
        ok(request, '/message/send', owner, { conversationId, stream: 'BROADCAST', content })

      const first = '偏好抵达前的首条广播'
      const second = '偏好抵达后的第二条广播'
      const unread = '停留讨论页时送达的广播'
      let firstFrameReceived = false
      page.on('websocket', socket => {
        if (new URL(socket.url()).pathname !== '/ws') return
        socket.on('framereceived', ({ payload }) => {
          const frame = JSON.parse(payload.toString())
          if (frame.type !== 'message') return
          const message = typeof frame.data === 'string' ? JSON.parse(decrypt(frame.data)) : frame.data
          if (message.stream === 'BROADCAST' && message.content === first) firstFrameReceived = true
        })
      })

      let releasePreferences!: () => void
      const gate = new Promise<void>(resolve => { releasePreferences = resolve })
      const routePreferences = '**/api/user/preferences'
      let serverPreferences: typeof preferences | undefined
      await page.route(routePreferences, async route => {
        if (route.request().method() !== 'GET') return route.continue()
        const response = await route.fetch()
        const result = await response.json() as Result<typeof preferences>
        if (result.code === 200) serverPreferences = result.data
        await gate
        await route.fulfill({ response })
      })

      let held: { desktop: string[]; sound: number }
      try {
        // 邀请码和测试会话只用于本次页面操作。
        await page.goto(`/channel/join/${channel.inviteCode}`)
        await page.getByRole('button', { name: '加入频道' }).click()
        await expect(page.locator('.channel-header-name')).toContainText(channel.name)
        await expect(page.locator('.stream-messages .stream-loading')).toHaveCount(0)
        await expect.poll(() => serverPreferences).toMatchObject(preferences)
        expect((await membership(request, member, channel.id)).muted).toBe(false)
        if (muted) {
          await ok(request, `/channel/${channel.id}/preferences`, member, { muted: true }, 'PATCH')
          const channelItem = page.locator('.channel-item').filter({ hasText: channel.name })
          await expect(channelItem.getByLabel('已静音')).toBeVisible()
        }
        await broadcast(first)
        await expect.poll(() => firstFrameReceived).toBe(true)
        await expect(page.getByText(first, { exact: true })).toHaveCount(1)
        await expect(page.getByText(first, { exact: true })).toBeVisible()
        expect(await cachedPreferences()).toBeNull()
        held = await observed()
        expect(held).toEqual({ desktop: [], sound: 0 })
      } finally {
        releasePreferences()
        await page.unrouteAll({ behavior: 'wait' })
      }

      await expect.poll(cachedPreferences).toMatchObject(preferences)
      const firstObserved = await observed()
      console.log(`BUG-9 ${name}: body visible with preferences held; first after release ${JSON.stringify(firstObserved)}`)
      expect.soft(firstObserved, '首条已呈现的广播应在偏好抵达后按开关各提示一次').toEqual(expected([first]))
      const unreadNav = page.getByRole('link', { name: '频道', exact: true })
      await expect.poll(async () => (await membership(request, member, channel.id)).unreadCount).toBe(0)
      await expect(unreadNav).not.toHaveAttribute('aria-description', /广播未读/)

      // 初始化普通消息监听后回到频道，确认两套监听同时存在时没有重复提示。
      const nav = page.locator('.sidebar-nav')
      const recommendations = page.waitForRequest(request => new URL(request.url()).pathname.startsWith('/api/group/recommended/'))
      await nav.getByRole('link', { name: '消息', exact: true }).click()
      await recommendations
      await nav.getByRole('link', { name: '频道', exact: true }).click()
      const item = page.locator('.channel-item').filter({ hasText: channel.name })
      await item.click()
      await broadcast(second)
      await expect(page.getByText(second, { exact: true })).toBeVisible()
      const secondObserved = await observed()
      expect(secondObserved.desktop.slice(firstObserved.desktop.length)).toEqual(expected([second]).desktop)
      expect(secondObserved.sound - firstObserved.sound).toBe(expected([second]).sound)

      await expect(unreadNav).not.toHaveAttribute('aria-description', /广播未读/)
      await page.getByRole('tab', { name: /^讨论/ }).click()
      await broadcast(unread)
      await expect(item.locator('.badge')).toHaveText('1')
      await expect(unreadNav).toHaveAttribute('aria-description', '1 条广播未读')
      await expect.poll(async () => (await membership(request, member, channel.id)).unreadCount).toBe(1)
      const unreadObserved = await observed()
      expect(unreadObserved.desktop.slice(secondObserved.desktop.length)).toEqual(expected([unread]).desktop)
      expect(unreadObserved.sound - secondObserved.sound).toBe(expected([unread]).sound)
      await page.getByRole('tab', { name: /^广播/ }).click()
      await expect(page.getByText(unread, { exact: true })).toBeVisible()
      await expect(unreadNav).not.toHaveAttribute('aria-description', /广播未读/)
      await expect.poll(async () => (await membership(request, member, channel.id)).unreadCount).toBe(0)

      let privateObserved: { desktop: string[]; sound: number } | undefined
      if (name === 'both enabled') {
        const direct = await request.post('/api/conversation/single', {
          headers: { Authorization: `Bearer ${owner.accessToken}` }, data: { otherUserId: member.userId }
        })
        const result = await direct.json()
        expect(result.code).toBe(200)
        const { id } = typeof result.data === 'string' ? JSON.parse(decrypt(result.data)) : result.data
        const content = '普通私聊通知回归'
        await ok(request, '/message/send', owner, { conversationId: id, content })
        await expect.poll(observed).toEqual({
          desktop: [...unreadObserved.desktop, content], sound: unreadObserved.sound + 1
        })
        privateObserved = await observed()
      }
      await testInfo.attach('notification-observations', {
        contentType: 'application/json',
        body: JSON.stringify({
          name, preferences, muted, firstFrameReceived, firstBodyVisibleBeforeRelease: true, held, firstObserved, secondObserved,
          unreadObserved, broadcastUnread: { channelAndGlobal: 1, afterOpeningBroadcast: 0 }, privateObserved
        }, null, 2)
      })
    })
  }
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

test('persists application results and sends one approval notice after concurrent decisions', async ({ request, page, browser }) => {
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
  const queue = () => ok<{ id: number; userId: number | string; reason: string }[]>(request, `/channel/${channel.id}/joinRequests`, owner)
  const requests = await queue()
  expect(requests).toHaveLength(1)
  expect(requests[0].reason).toBe('验收理由')
  const approve = `/channel/joinRequest/${requests[0].id}/handle?action=AGREE`
  const outcomes = await Promise.all([api(request, approve, owner, {}), api(request, approve, reviewer, {})])
  expect(outcomes.filter(row => row.code === 200)).toHaveLength(1)
  // 已处理的申请不再出现在管理端待处理队列
  expect(await queue()).toHaveLength(0)
  const notices = await ok<{ type: string; sourceId: number }[]>(request, `/notification/unread/${applicant.userId}`, applicant)
  expect(notices.filter(row => row.type === 'CHANNEL_JOIN_AGREED')).toHaveLength(1)
  await page.reload()
  await page.getByRole('button', { name: '我的频道申请' }).click()
  await expect(page.getByRole('dialog', { name: '我的频道申请' }).getByText('已通过', { exact: true })).toBeVisible()
  await ok(request, `/channel/${channel.id}/join`, second, {})
  expect((await queue()).map(row => String(row.userId))).toEqual([String(second.userId)])
  await ok(request, '/channel/join/invite/' + channel.inviteCode, second, {})
  // 被邀请先加入后，待处理申请随即移出队列
  expect(await queue()).toHaveLength(0)
  const results = await ok<{ items: { status: string; joined: boolean }[] }>(request, '/channel/applications', second)
  expect(results.items).toMatchObject([{ status: 'INVITED', joined: true }])
  // 审批与邀请加入写入的申请时间同源，相差不应超过一分钟
  const applicationHistory = (user: Session) => ok<{ items: { status: string; updateTime: string }[] }>(request, '/channel/applications', user)
  const [approved, invited] = await Promise.all([applicationHistory(applicant), applicationHistory(second)])
  expect(approved.items[0]).toMatchObject({ status: 'AGREED' })
  expect(invited.items[0]).toMatchObject({ status: 'INVITED' })
  expect(Math.abs(Date.parse(approved.items[0].updateTime) - Date.parse(invited.items[0].updateTime))).toBeLessThan(60_000)
  const settingsPage = await browser.newPage({ baseURL })
  try {
    await install(settingsPage, owner)
    await settingsPage.goto(`/channels?channel=${channel.id}`)
    await settingsPage.getByRole('button', { name: '频道设置' }).click()
    const settings = settingsPage.getByRole('dialog', { name: '频道设置' })
    await expect(settings.getByText('暂无待处理的加入申请')).toBeVisible()
    await expect(settings.getByRole('button', { name: '同意' })).toHaveCount(0)
  } finally {
    await settingsPage.close()
  }

  const closed = await ok<Channel>(request, '/channel', owner, { name: '终止审批验收', type: 'PUBLIC', needAudit: 1 })
  await ok(request, `/channel/${closed.id}/join`, applicant, {})
  await ok(request, `/channel/${closed.id}`, owner, undefined, 'DELETE')
  const history = await ok<{ items: { status: string; channelName: string | null; joined: boolean }[] }>(request, '/channel/applications', applicant)
  expect(history.items[0]).toMatchObject({ status: 'CANCELLED', channelName: null, joined: false })
})

test('AC-18 / AC-19 uses the last invitation place once and joins with an existing login through a default link', async ({ request, page, browser }) => {
  const owner = await account(request)
  const credentials = { username: `returning_${randomUUID()}`, password: 'IntegrationOnly!123' }
  const member = await ok<Session>(request, '/auth/register', undefined, credentials)
  const channel = await ok<Channel>(request, '/channel', owner, { name: `可控邀请 ${randomUUID().slice(0, 8)}`, type: 'PRIVATE' })
  const invites = `/channel/${channel.id}/invites`
  const once = await ok<Invite>(request, invites, owner, { note: '一次', maxUses: 1 })
  expect(once).toMatchObject({ expiresAt: null, maxUses: 1 })
  expect((await api(request, invites, member)).code).toBe(403)
  const keys = [randomUUID().replaceAll('-', '').repeat(2), randomUUID().replaceAll('-', '').repeat(2)]
  const joins = await Promise.all(keys.map(signupKey => api<Session>(request, '/auth/channel-signup', undefined, { code: once.code, signupKey })))
  const winner = joins.findIndex(result => result.code === 200)
  expect(joins.filter(result => result.code === 200)).toHaveLength(1)
  expect(joins[1 - winner]).toMatchObject({ code: 404, msg: '邀请链接无效' })
  const retry = await ok<Session>(request, '/auth/channel-signup', undefined, { code: once.code, signupKey: keys[winner] })
  expect(retry.userId).toBe(joins[winner].data.userId)
  expect((await ok<Invite[]>(request, invites, owner)).find(row => row.id === once.id)).toMatchObject({
    status: 'EXHAUSTED', usedCount: 1
  })
  const settingsPage = await browser.newPage({ baseURL })
  try {
    await install(settingsPage, owner)
    await settingsPage.goto(`/channels?channel=${channel.id}`)
    await settingsPage.getByRole('button', { name: '频道设置' }).click()
    const settings = settingsPage.getByRole('dialog', { name: '频道设置' })
    await expect(settings.getByText(/次数已用尽 · 1 次使用/)).toBeVisible()
    await settings.getByRole('button', { name: '新建邀请链接' }).click()
    const newInvite = settingsPage.getByRole('dialog', { name: '新建邀请链接' })
    await newInvite.getByRole('textbox', { name: '内部备注' }).fill('设置面板邀请')
    await expect(newInvite.getByLabel('到期时间（可选，当前时区）')).toHaveValue('')
    await expect(newInvite.getByRole('spinbutton', { name: '成功入频次数上限' })).toHaveValue('')
    await newInvite.getByRole('button', { name: '创建链接' }).click()
    await expect(settings.getByRole('listitem').filter({ hasText: '设置面板邀请' })).toContainText('不设到期时间')
  } finally {
    await settingsPage.close()
  }
  await ok(request, `${invites}/${once.id}`, owner, undefined, 'DELETE')
  expect((await api(request, `/channel/invite/${once.code}/preview`)).code).toBe(404)
  const spare = (await ok<Invite[]>(request, invites, owner)).find(row => row.note === '设置面板邀请')!
  expect(spare).toMatchObject({ status: 'ACTIVE', expiresAt: null, maxUses: null })

  await page.goto('/channel/join/' + spare.code)
  await expect(page.getByRole('heading', { name: channel.name })).toBeVisible()
  expect(await page.evaluate(() => localStorage.getItem('userId'))).toBeNull()
  await page.getByRole('button', { name: '登录已有账号' }).click()
  await page.getByPlaceholder('请输入用户名或邮箱').fill(credentials.username)
  await page.getByPlaceholder('请输入密码').fill(credentials.password)
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await expect(page).toHaveURL(new RegExp('/channel/join/' + spare.code + '$'))
  await page.getByRole('button', { name: '加入频道', exact: true }).click()
  await expect(page.locator('.channel-header-name')).toContainText(channel.name)
  expect(await page.evaluate(() => localStorage.getItem('userId'))).toBe(String(member.userId))
})

test('AC-19 displays an optional expiry in the browser time zone and joins through that link', async ({ request, page, browser }) => {
  const [owner, manager] = await Promise.all([account(request), account(request)])
  const channel = await ok<Channel>(request, '/channel', owner, { name: '邀请时间验收', type: 'PRIVATE' })
  const invites = `/channel/${channel.id}/invites`
  await ok(request, '/channel/join/invite/' + channel.inviteCode, manager, {})
  expect((await api(request, invites, manager, {})).code).toBe(403)
  await ok(request, `/channel/${channel.id}/admin`, owner, { userId: manager.userId, isAdmin: true })

  const timeZone = 'America/New_York'
  const locale = 'en-US'
  const expires = new Date(Date.now() + 86_400_000)
  expires.setUTCHours(17, 0, 0, 0)
  const parts = new Intl.DateTimeFormat(locale, {
    timeZone, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23'
  }).formatToParts(expires)
  const part = (type: Intl.DateTimeFormatPartTypes) => parts.find(item => item.type === type)!.value
  const localTime = `${part('year')}-${part('month')}-${part('day')}T${part('hour')}:${part('minute')}`
  const settingsPage = await browser.newPage({ baseURL, locale, timezoneId: timeZone })
  try {
    await install(settingsPage, manager)
    await settingsPage.goto(`/channels?channel=${channel.id}`)
    await settingsPage.getByRole('button', { name: '频道设置' }).click()
    const settings = settingsPage.getByRole('dialog', { name: '频道设置' })
    const open = settings.getByRole('button', { name: '新建邀请链接' })
    const form = settingsPage.getByRole('dialog', { name: '新建邀请链接' })
    const dateInput = form.getByLabel('到期时间（可选，当前时区）')
    await open.click()
    await dateInput.fill('2020-01-15T12:00')
    await form.getByRole('button', { name: '创建链接' }).click()
    await expect(settingsPage.getByText('到期时间必须晚于当前时间', { exact: true })).toBeVisible()
    await form.getByRole('button', { name: /关闭|close this dialog/i }).click()
    await expect(form).toBeHidden()
    await open.click()
    await expect(dateInput).toHaveValue('')
    await dateInput.fill(localTime)
    await form.getByRole('textbox', { name: '内部备注' }).fill('浏览器设定到期')
    await form.getByRole('button', { name: '创建链接' }).click()
    await expect(settings.getByRole('listitem').filter({ hasText: '浏览器设定到期' }))
      .toContainText(`${expires.toLocaleString(locale, { timeZone })} 到期`)
  } finally {
    await settingsPage.close()
  }
  const timed = (await ok<Invite[]>(request, invites, owner)).find(row => row.note === '浏览器设定到期')!
  expect(timed.expiresAt && Date.parse(timed.expiresAt)).toBe(expires.getTime())
  expect(timed.maxUses).toBeNull()
  await page.goto('/channel/join/' + timed.code)
  await expect(page.getByRole('heading', { name: channel.name })).toBeVisible()
  await page.getByRole('button', { name: '以访客身份加入' }).click()
  await expect(page.locator('.channel-header-name')).toContainText(channel.name)
  await expect(page.getByRole('link', { name: '完善账号' })).toBeVisible()
  expect((await ok<Invite[]>(request, invites, owner)).find(row => row.id === timed.id)?.usedCount).toBe(1)
})

test('keeps private reports scoped to the reporter and platform review and permits a withdrawn application to be resubmitted', async ({ request, page }) => {
  const [owner, member] = await Promise.all([account(request), account(request)])
  const admin = await ok<Session>(request, '/auth/login', undefined, {
    username: process.env.WUJIE_CHANNEL_ADMIN_USER || 'channel_admin_verify',
    password: process.env.WUJIE_CHANNEL_ADMIN_PASSWORD || 'IntegrationOnly!123'
  })
  const requested = await ok<Channel>(request, '/channel', owner, { name: '撤回申请', type: 'PUBLIC', needAudit: 1 })
  await ok(request, `/channel/${requested.id}/join`, member, {})
  const firstRequest = await ok<{ items: { id: number }[] }>(request, '/channel/applications', member)
  await ok(request, `/channel/applications/${firstRequest.items[0].id}`, member, undefined, 'DELETE')
  // 撤回后的申请不再出现在管理端待处理队列
  expect(await ok(request, `/channel/${requested.id}/joinRequests`, owner)).toHaveLength(0)
  expect(await ok(request, `/channel/${requested.id}/join`, member, {})).toBe('REQUESTED')
  await ok(request, `/channel/${requested.id}`, owner, { needAudit: 0 }, 'PUT')
  expect(await ok(request, `/channel/${requested.id}/join`, member, {})).toBe('PENDING')
  const channel = await ok<Channel>(request, '/channel', owner, { name: '私密举报验收', type: 'PRIVATE' })
  await ok(request, '/channel/join/invite/' + channel.inviteCode, member, {})
  const { conversationId } = await membership(request, owner, channel.id)
  const message = await ok<{ id: number }>(request, '/message/send', owner,
    { conversationId, stream: 'DISCUSSION', content: '私密原文只供频道成员查看' })
  const submission = { requestId: randomUUID(), reason: 'SPAM', explanation: '用户主动填写的说明', messageId: message.id }
  const [first, second] = await Promise.all([
    ok<string>(request, `/channel/${channel.id}/reports`, member, submission),
    ok<string>(request, `/channel/${channel.id}/reports`, member, submission)
  ])
  expect(first).toBe(second)
  expect((await api(request, '/admin/channel-reports', owner)).code).toBe(403)
  const queue = await ok<{ items: Record<string, unknown>[] }>(request, '/admin/channel-reports', admin)
  const report = queue.items.find(row => row.id === first)
  expect(report).toMatchObject({ explanation: submission.explanation, messageId: String(message.id) })
  expect(JSON.stringify(report)).not.toContain('私密原文')
  expect(report).not.toHaveProperty('members')
  await ok(request, `/admin/channel-reports/${first}`, admin, { status: 'RESOLVED', resolution: '已记录并完成处理' }, 'PUT')
  await ok(request, `/channel/${channel.id}/member/${member.userId}`, owner, undefined, 'DELETE')
  expect((await api(request, `/channel/${channel.id}/reports`, member, { ...submission, requestId: randomUUID() })).code).toBe(403)
  await install(page, member)
  await page.goto('/channels')
  await page.getByRole('button', { name: '我的举报' }).click()
  await expect(page.getByRole('dialog', { name: '我的举报' }).getByText('已记录并完成处理')).toBeVisible()
})

test('publishes scheduled code once and opens related discussion with source and metrics', async ({ request, page, browser }) => {
  const [owner, member] = await Promise.all([account(request), account(request)])
  const channel = await ok<Channel>(request, '/channel', owner, { name: '定时广播验收', type: 'PUBLIC' })
  await ok(request, `/channel/${channel.id}/join`, member, {})
  const endpoint = `/channel/${channel.id}/broadcast-plans`
  type Plan = { id: string; state: string; version: number; messageId: string }
  const requestId = randomUUID()
  const original = await ok<Plan>(request, endpoint, owner, { requestId, content: 'hello()', contentType: 'CODE' })
  expect(original.state).toBe('DRAFT')
  expect((await ok<Plan>(request, endpoint, owner, { requestId, content: 'hello()', contentType: 'CODE' })).id).toBe(original.id)
  expect((await api(request, endpoint, member)).code).toBe(403)
  const scheduled = await ok<Plan>(request, `${endpoint}/${original.id}`, owner, {
    action: 'SAVE', version: original.version, content: 'hello()', contentType: 'CODE', dueAt: new Date(Date.now() + 3200).toISOString()
  }, 'PATCH')
  expect(scheduled.state).toBe('SCHEDULED')
  const list = () => ok<{ items: Plan[] }>(request, endpoint, owner)
  await expect.poll(async () => (await list()).items[0].state, { timeout: 12500 }).toBe('SENT')
  const plan = (await list()).items[0]
  const matches = await ok<{ items: { messageId: string }[] }>(request, `/channel/${channel.id}/search?keyword=hello()`, owner)
  expect(matches.items.map(row => row.messageId)).toEqual([plan.messageId])

  await install(page, member)
  await page.goto(`/channels?channel=${channel.id}&topic=${plan.messageId}`)
  await expect(page.getByText('相关讨论', { exact: true })).toBeVisible()
  const discussion = page.getByPlaceholder('参与讨论，@ 成员或引用回复…')
  await discussion.fill('我从广播进入讨论')
  await discussion.press('Enter')
  await expect(page.getByText('我从广播进入讨论', { exact: true })).toBeVisible()
  await page.getByRole('button', { name: '查看原广播', exact: true }).first().click()
  await expect(page.locator('.channel-history .anchor')).toContainText('hello()')
  const stats = await ok(request, `/channel/${channel.id}/metrics?days=7`, owner)
  expect(stats).toMatchObject({ days: 7, joined: 2, left: 0, discussionMessages: 1 })
  expect((await api(request, `/channel/${channel.id}/metrics`, member)).code).toBe(403)
  const separate = await ok<Channel>(request, '/channel', owner, { name: '另一个频道', type: 'PRIVATE' })
  const { conversationId } = await membership(request, owner, separate.id)
  expect((await api(request, '/message/send', owner, {
    conversationId, stream: 'DISCUSSION', content: '跨频道关联', broadcastTopicId: plan.messageId
  })).code).toBe(403)
  const publisherPage = await browser.newPage({ baseURL })
  try {
    await install(publisherPage, owner)
    await publisherPage.goto(`/channels?channel=${channel.id}`)
    await publisherPage.getByRole('button', { name: '频道操作' }).click()
    await publisherPage.getByText('广播计划', { exact: true }).click()
    const plans = publisherPage.getByRole('dialog', { name: '广播计划' })
    await plans.getByRole('button', { name: '新建计划' }).click()
    const editor = publisherPage.getByRole('dialog', { name: '新建广播计划' })
    await editor.getByRole('textbox', { name: '广播内容' }).fill('设置面板草稿')
    await editor.getByRole('button', { name: '存为草稿' }).click()
    await expect(plans.getByText('设置面板草稿', { exact: true })).toBeVisible()
  } finally {
    await publisherPage.close()
  }
})

test('keeps invitations paused and records an unpublished schedule outcome until the owner reschedules', async ({ request }) => {
  const owner = await account(request)
  const admin = await ok<Session>(request, '/auth/login', undefined, {
    username: process.env.WUJIE_CHANNEL_ADMIN_USER || 'channel_admin_verify',
    password: process.env.WUJIE_CHANNEL_ADMIN_PASSWORD || 'IntegrationOnly!123'
  })
  const channel = await ok<Channel>(request, '/channel', owner, { name: '暂停时的广播计划', type: 'PRIVATE' })
  type Plan = { id: string; state: string; version: number; errorText: string }
  const endpoint = `/channel/${channel.id}/broadcast-plans`
  const plan = await ok<Plan>(request, endpoint, owner, {
    requestId: randomUUID(), content: '暂停后应等待重新安排', contentType: 'TEXT', dueAt: new Date(Date.now() + 3000).toISOString()
  })
  const moderationPath = `/api/admin/channels/${channel.id}`
  const headers = { Authorization: `Bearer ${admin.accessToken}` }
  async function moderate(action: string) {
    const detail = await request.get(moderationPath, { headers })
    const expectedVersion = detail.headers()['x-channel-moderation-version']
    const response = await request.post(moderationPath + '/actions', {
      headers: { ...headers, 'Idempotency-Key': randomUUID() },
      data: { action, expectedVersion, internalReason: '隔离测试', publicExplanation: '隔离环境的状态测试' }
    })
    const result = await response.json()
    expect(result.code, result.msg).toBe(200)
  }
  await moderate('SUSPEND')
  expect((await api<{ reason?: string }>(request, `/channel/invite/${channel.inviteCode}/preview`)).data.reason).toBe('CHANNEL_SUSPENDED')
  const list = () => ok<{ items: Plan[] }>(request, endpoint, owner)
  await expect.poll(async () => (await list()).items[0].state, { timeout: 12500 }).toBe('FAILED')
  expect((await list()).items[0].errorText).toBe('频道已暂停')
  const notices = await ok<{ type: string }[]>(request, `/notification/unread/${owner.userId}`, owner)
  expect(notices.filter(row => row.type === 'CHANNEL_PLAN_FAILED')).toHaveLength(1)
  await moderate('RESTORE')
  expect((await api(request, `/channel/invite/${channel.inviteCode}/preview`)).code).toBe(200)
  expect((await list()).items[0]).toMatchObject({ id: plan.id, state: 'FAILED' })
})

test('shares a source-checked channel summary and charges only its creator once', async ({ request, page }) => {
  test.skip(process.env.WUJIE_CHANNEL_SUMMARY_MOCK_ENABLED !== '1', 'Requires the local model fixture and growth ledger')
  const [owner, member] = await Promise.all([account(request), account(request)])
  const channel = await ok<Channel>(request, '/channel', owner, { name: '小结验收', type: 'PRIVATE' })
  await ok(request, '/channel/join/invite/' + channel.inviteCode, member, {})
  const { conversationId } = await membership(request, owner, channel.id)
  const note = await ok<{ id: number }>(request, '/message/send', owner,
    { conversationId, stream: 'DISCUSSION', content: '明天完成频道验收' })
  const balance = (viewer: Session) => ok<{ balance: string }>(request, '/ai-credits/me', viewer).then(data => Number(data.balance))
  const initial = await balance(owner)
  const memberInitial = await balance(member)
  const endpoint = `/channel/${channel.id}/discussion-summary`
  const requestId = randomUUID()
  expect((await api(request, endpoint, member, { requestId })).code).toBe(403)
  const generated = await ok<{ id: string; summary: { points: { text: string; citations: string[] }[] } }>(request, endpoint, owner, { requestId })
  expect(generated.summary.points[0].citations).toEqual([String(note.id)])
  expect((await ok<{ id: string }>(request, endpoint, owner, { requestId })).id).toBe(generated.id)
  expect(await balance(owner)).toBe(initial - 1)
  expect(await balance(member)).toBe(memberInitial)
  await install(page, member)
  await page.goto(`/channels?channel=${channel.id}`)
  await page.getByRole('button', { name: '频道操作' }).click()
  await page.getByText('讨论小结', { exact: true }).click()
  await page.getByRole('button', { name: '原消息 1' }).click()
  await expect(page.locator('.channel-history .anchor')).toContainText('明天完成频道验收')
  await ok(request, `/message/recall/${note.id}?userId=${owner.userId}`, owner, undefined, 'PUT')
  expect((await ok<{ latest: unknown }>(request, endpoint, member)).latest).toBeNull()
})

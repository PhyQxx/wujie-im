import { expect, test, type APIRequestContext, type Locator, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { decrypt } from '../src/utils/crypto'

const baseURL = process.env.WUJIE_E2E_FRONTEND_URL || 'http://localhost:3001'
test.use({ baseURL })

interface Box { x: number; y: number; width: number; height: number }

function disjoint(a: Box, b: Box) {
  return (a.x + a.width <= b.x + 0.5)
    || (a.x >= b.x + b.width - 0.5)
    || (a.y + a.height <= b.y + 0.5)
    || (a.y >= b.y + b.height - 0.5)
}

async function assertToolbarDoesNotOverlapMessage(row: Locator, list: Locator) {
  const actions = row.locator('.msg-actions')
  await expect(actions).toBeVisible()
  const bar = await actions.boundingBox()
  const listBox = await list.boundingBox()
  expect(bar).not.toBeNull()
  expect(listBox).not.toBeNull()

  // Must stay horizontally within the message list container
  expect(bar!.x).toBeGreaterThanOrEqual(listBox!.x)
  expect(bar!.x + bar!.width).toBeLessThanOrEqual(listBox!.x + listBox!.width + 1)

  for (const selector of ['.msg-bubble', '.msg-time', '.stream-meta']) {
    const target = row.locator(selector)
    if (await target.count() > 0 && await target.first().isVisible()) {
      const box = await target.first().boundingBox()
      expect(box).not.toBeNull()
      expect(
        disjoint(bar!, box!),
        `Toolbar ${JSON.stringify(bar)} overlapped ${selector} ${JSON.stringify(box)}`
      ).toBe(true)
    }
  }
}

async function setupMockChannel(page: Page, viewerId: number) {
  const now = new Date().toISOString()
  const channel = {
    id: 10, name: '产品公告频道', description: '频道说明', type: 'PUBLIC', category: 'PRODUCT',
    needAudit: 0, ownerId: 1, role: viewerId === 1 ? 'OWNER' : 'MEMBER', memberCount: 3, conversationId: 101,
    unreadCount: 0, discussionUnread: 0, pinned: false, muted: false, status: 'ACTIVE', moderationVersion: '0'
  }
  const members = [
    { userId: 1, username: 'owner_lin', nickname: '林频道主', role: 'OWNER' },
    { userId: 2, username: 'alice', nickname: 'Alice', role: 'MEMBER' },
    { userId: 3, username: 'bob', nickname: 'Bob', role: 'MEMBER' }
  ]
  const broadcastMessages = [
    // 存量加入消息：数据库中以频道主 senderId=1、contentType=SYSTEM 落库
    { id: 1001, conversationId: 101, senderId: 1, content: 'alice 加入了频道', contentType: 'SYSTEM', status: 'SENT', stream: 'BROADCAST', createTime: now },
    { id: 1002, conversationId: 101, senderId: 1, content: '欢迎来到产品公告频道，这里会发布版本更新与重要通知。这是一条较长的广播消息，用于验证悬浮工具条绝不遮挡正文、时间与已读人数。', contentType: 'TEXT', status: 'SENT', stream: 'BROADCAST', createTime: now, readCount: 2 },
    { id: 1003, conversationId: 101, senderId: 2, senderName: 'Alice', content: '短广播测试', contentType: 'TEXT', status: 'SENT', stream: 'BROADCAST', createTime: now, readCount: 1 }
  ]
  const discussionMessages = [
    { id: 2001, conversationId: 101, senderId: 1, content: 'bob 加入了频道', contentType: 'SYSTEM', status: 'SENT', stream: 'DISCUSSION', createTime: now },
    { id: 2002, conversationId: 101, senderId: 2, senderName: 'Alice', content: '大家好，请问这次发布的功能什么时候上线？', contentType: 'TEXT', status: 'SENT', stream: 'DISCUSSION', createTime: now },
    { id: 2003, conversationId: 101, senderId: 1, content: '预计本周完成验证后上线，有任何建议都可以直接在讨论区反馈。'.repeat(2), contentType: 'TEXT', status: 'SENT', stream: 'DISCUSSION', createTime: now }
  ]

  await page.addInitScript((uid: number) => {
    localStorage.setItem('accessToken', 'e2e-token')
    localStorage.setItem('userId', String(uid))
    localStorage.setItem(`im:preferences:${uid}`, JSON.stringify({ message: true, desktop: false, sound: false, showOnline: true, allowPm: true }))
  }, viewerId)

  await page.routeWebSocket('**/ws', () => {})
  await page.route(url => url.pathname.startsWith('/api/'), async route => {
    const u = new URL(route.request().url())
    const p = u.pathname
    let data: unknown = []
    if (p === '/api/desktop/available') data = true
    else if (p === `/api/user/${viewerId}`) {
      const m = members.find(row => row.userId === viewerId)!
      data = { id: m.userId, username: m.username, nickname: m.nickname, role: 'USER' }
    } else if (p === '/api/user/preferences') data = { message: true, desktop: false, sound: false, showOnline: true, allowPm: true }
    else if (p === `/api/conversation/list/${viewerId}`) data = []
    else if (p === '/api/conversation/personal-state/sync') data = { preferences: {}, saved: [] }
    else if (p === '/api/channel/list') data = [channel]
    else if (p === '/api/channel/10/members') data = members
    else if (p === '/api/conversation/101/messages') {
      data = u.searchParams.get('stream') === 'DISCUSSION' ? discussionMessages : broadcastMessages
    } else if (p === '/api/sticker/availability') data = { enabled: false }
    await route.fulfill({ json: { code: 200, data } })
  })

  await page.goto('/channels?channel=10')
  await expect(page.locator('.stream-messages:visible .message-row')).toHaveCount(3)
}

test('channel join system messages render consistently in broadcast and discussion and survive reload', async ({ page }) => {
  await setupMockChannel(page, 1)

  const checkSystemNotice = async (expectedText: string) => {
    const sysRow = page.locator('.stream-messages:visible .message-row.system')
    await expect(sysRow).toHaveCount(1)
    await expect(sysRow.locator('.system-badge')).toHaveText('系统')
    await expect(sysRow.locator('.system-content')).toHaveText(expectedText)
    await expect(sysRow.locator('.msg-avatar')).toHaveCount(0)
    await expect(sysRow.locator('.msg-sender')).toHaveCount(0)
    await expect(sysRow.locator('.msg-bubble')).toHaveCount(0)
    await expect(sysRow.locator('.msg-actions')).toHaveCount(0)
    await expect(sysRow.locator('.stream-meta')).toHaveCount(0)

    const notice = sysRow.locator('.system-notice')
    const sysBg = await notice.evaluate(el => getComputedStyle(el).backgroundColor)
    const outgoingBg = await page.locator('.stream-messages:visible .message-row.outgoing .msg-bubble').first()
      .evaluate(el => getComputedStyle(el).backgroundColor)
    const incomingBg = await page.locator('.stream-messages:visible .message-row.incoming .msg-bubble').first()
      .evaluate(el => getComputedStyle(el).backgroundColor)
    expect(sysBg).not.toBe(outgoingBg)
    expect(sysBg).not.toBe(incomingBg)
    return sysBg
  }

  const broadcastBg = await checkSystemNotice('alice 加入了频道')

  await page.getByRole('tab', { name: '讨论' }).click()
  await expect(page.locator('.stream-messages:visible .message-row')).toHaveCount(3)
  const discussionBg = await checkSystemNotice('bob 加入了频道')
  expect(discussionBg).toBe(broadcastBg)

  // 刷新后系统样式保持稳定
  await page.reload()
  await expect(page.locator('.stream-messages:visible .message-row')).toHaveCount(3)
  await checkSystemNotice('alice 加入了频道')

  // 切换为普通成员视角重进：同样无频道主头像/昵称归属
  await setupMockChannel(page, 2)
  await checkSystemNotice('alice 加入了频道')
})

test('hover toolbar never obscures content, time, or read info in broadcast, discussion, and narrow viewport', async ({ page }, info) => {
  await setupMockChannel(page, 1)

  const list = page.locator('.stream-messages:visible')
  const broadcastOutgoing = list.locator('.message-row.outgoing').first()
  const broadcastIncoming = list.locator('.message-row.incoming').first()

  // 1. Broadcast outgoing (long)
  await broadcastOutgoing.locator('.msg-bubble').hover()
  await assertToolbarDoesNotOverlapMessage(broadcastOutgoing, list)
  await page.screenshot({ path: info.outputPath('after-broadcast-hover.png') })

  // Hover away -> no residue
  await page.locator('.channel-header').hover()
  await expect(broadcastOutgoing.locator('.msg-actions')).toBeHidden()

  // 2. Broadcast incoming (short) + click save then hover away -> no residue
  await broadcastIncoming.locator('.msg-bubble').hover()
  await assertToolbarDoesNotOverlapMessage(broadcastIncoming, list)
  await broadcastIncoming.locator('.msg-actions').getByRole('button', { name: '收藏', exact: true }).click()
  await page.locator('.channel-header').hover()
  await expect(broadcastIncoming.locator('.msg-actions')).toBeHidden()

  // 3. Discussion tab (incoming & outgoing)
  await page.getByRole('tab', { name: '讨论' }).click()
  await expect(list.locator('.message-row')).toHaveCount(3)
  const discussionIncoming = list.locator('.message-row.incoming').first()
  const discussionOutgoing = list.locator('.message-row.outgoing').first()

  await discussionIncoming.locator('.msg-bubble').hover()
  await assertToolbarDoesNotOverlapMessage(discussionIncoming, list)
  await page.screenshot({ path: info.outputPath('after-discussion-hover.png') })

  await discussionOutgoing.locator('.msg-bubble').hover()
  await assertToolbarDoesNotOverlapMessage(discussionOutgoing, list)

  await page.locator('.channel-header').hover()
  await expect(discussionOutgoing.locator('.msg-actions')).toBeHidden()

  // 4. Narrow viewport (375x760)
  await page.setViewportSize({ width: 375, height: 760 })
  await page.getByRole('tab', { name: '广播' }).click()
  await expect(list.locator('.message-row')).toHaveCount(3)
  await page.waitForTimeout(260)
  await broadcastOutgoing.focus()
  await assertToolbarDoesNotOverlapMessage(broadcastOutgoing, list)
  await page.screenshot({ path: info.outputPath('after-narrow-hover.png') })
})

const runIsolated = process.env.WUJIE_RUN_ISOLATED_HTTP_TESTS === '1' || process.env.WUJIE_RUN_ISOLATED_CHANNEL_SYSTEM_TESTS === '1'

async function registerUser(request: APIRequestContext, prefix: string) {
  const username = `${prefix}_${randomUUID().slice(0, 8)}`
  const res = await request.post('/api/auth/register', { data: { username, password: 'Password123!' } })
  const json = await res.json()
  expect(json.code, json.msg).toBe(200)
  return { username, userId: Number(json.data.userId), token: String(json.data.accessToken) }
}

test('isolated backend: real join emits system notice, preserves unread, and hover toolbar never obscures content', async ({ page, request }, info) => {
  test.skip(!runIsolated, 'Set WUJIE_RUN_ISOLATED_HTTP_TESTS=1 against an isolated backend')

  const owner = await registerUser(request, 'sysowner')
  const member = await registerUser(request, 'sysjoiner')
  const createRes = await request.post('/api/channel', {
    headers: { Authorization: `Bearer ${owner.token}` },
    data: { name: `系统样式验收_${randomUUID().slice(0, 4)}`, type: 'PUBLIC', needAudit: 0 }
  })
  const channel = (await createRes.json()).data

  const joinRes = await request.post(`/api/channel/${channel.id}/join`, {
    headers: { Authorization: `Bearer ${member.token}` },
    data: {}
  })
  expect((await joinRes.json()).code).toBe(200)

  // Verify unread count semantics on real backend before member opens broadcast tab
  const memberChannelsRes = await request.get('/api/channel/list', { headers: { Authorization: `Bearer ${member.token}` } })
  const memberSummary = (await memberChannelsRes.json()).data.find((c: any) => c.id === channel.id)
  expect(memberSummary.unreadCount).toBe(1)

  const ownerChannelsRes = await request.get('/api/channel/list', { headers: { Authorization: `Bearer ${owner.token}` } })
  const ownerSummary = (await ownerChannelsRes.json()).data.find((c: any) => c.id === channel.id)
  expect(ownerSummary.unreadCount).toBe(0)

  // Verify real API message list: SYSTEM join message has contentType=SYSTEM and no readCount
  const historyRes = await request.get(`/api/conversation/${ownerSummary.conversationId}/messages?stream=BROADCAST&limit=30`, {
    headers: { Authorization: `Bearer ${owner.token}` }
  })
  const historyJson = await historyRes.json()
  const historyMsgs = typeof historyJson.data === 'string' ? JSON.parse(decrypt(historyJson.data)) : historyJson.data
  const joinMsg = historyMsgs.find((m: any) => m.content === `${member.username} 加入了频道`)
  expect(joinMsg).toBeTruthy()
  expect(joinMsg.contentType).toBe('SYSTEM')
  expect(joinMsg.readCount ?? null).toBeNull()

  // Publish one broadcast and one discussion message
  await request.post('/api/message/send', {
    headers: { Authorization: `Bearer ${owner.token}` },
    data: { conversationId: ownerSummary.conversationId, stream: 'BROADCAST', contentType: 'TEXT', content: '真实后端广播消息：验证悬浮操作条不遮挡正文与已读人数。' }
  })
  await request.post('/api/message/send', {
    headers: { Authorization: `Bearer ${member.token}` },
    data: { conversationId: memberSummary.conversationId, stream: 'DISCUSSION', contentType: 'TEXT', content: '真实后端讨论消息：验证讨论流悬浮操作条。' }
  })

  // Open as member in real Chrome
  await page.addInitScript(({ token, userId }: { token: string; userId: number }) => {
    localStorage.setItem('accessToken', token)
    localStorage.setItem('userId', String(userId))
  }, { token: member.token, userId: member.userId })

  await page.goto(`/channels?channel=${channel.id}`)
  const list = page.locator('.stream-messages:visible')
  const sysRow = list.locator('.message-row.system')
  await expect(sysRow).toHaveCount(1)
  await expect(sysRow.locator('.system-badge')).toHaveText('系统')
  await expect(sysRow.locator('.system-content')).toHaveText(`${member.username} 加入了频道`)
  await expect(sysRow.locator('.msg-avatar')).toHaveCount(0)
  await expect(sysRow.locator('.msg-sender')).toHaveCount(0)
  await expect(sysRow.locator('.msg-actions')).toHaveCount(0)

  // Opening broadcast clears unreadCount to 0 on real backend
  await expect.poll(async () => {
    const r = await request.get('/api/channel/list', { headers: { Authorization: `Bearer ${member.token}` } })
    return (await r.json()).data.find((c: any) => c.id === channel.id).unreadCount
  }).toBe(0)

  // Hover real broadcast message
  const bRow = list.locator('.message-row.incoming').first()
  await bRow.locator('.msg-bubble').hover()
  await assertToolbarDoesNotOverlapMessage(bRow, list)
  await page.screenshot({ path: info.outputPath('after-real-backend-channel.png') })

  // Switch to Discussion and hover real discussion message
  await page.getByRole('tab', { name: /^讨论/ }).click()
  const dRow = list.locator('.message-row.outgoing').first()
  await expect(dRow).toBeVisible()
  await dRow.locator('.msg-bubble').hover()
  await assertToolbarDoesNotOverlapMessage(dRow, list)

  // Reload and verify persistence
  await page.reload()
  await expect(list.locator('.message-row.system .system-content')).toHaveText(`${member.username} 加入了频道`)
})

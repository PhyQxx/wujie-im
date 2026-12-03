import assert from 'node:assert/strict'
import { createDecipheriv, randomUUID } from 'node:crypto'

if (process.env.WUJIE_RUN_ISOLATED_HTTP_TESTS !== '1') throw new Error('本脚本只允许在明确启用的隔离环境运行')
const api = 'http://127.0.0.1:19083/api'
const id = () => randomUUID()
const password = 'IntegrationOnly!123'

function decode(path, data) {
  if (typeof data !== 'string' || !/^\/(conversation|message|group|friend)\//.test(path)) return data
  const key = 'wujie-im-aes-256-key-2024-change-in-production'.slice(0, 32)
  const cipher = createDecipheriv('aes-256-cbc', key, '1234567890123456')
  return JSON.parse(cipher.update(data, 'base64', 'utf8') + cipher.final('utf8'))
}

async function call(path, { token, method = 'GET', body, status = 200 } = {}) {
  const form = body instanceof FormData
  const response = await fetch(api + path, { method, headers: {
    ...(token ? { Authorization: 'Bearer ' + token } : {}),
    ...(body && !form ? { 'Content-Type': 'application/json' } : {})
  }, body: body && (form ? body : JSON.stringify(body)) })
  const result = await response.json()
  assert.equal(result.code, status, method + ' ' + path + ' · ' + JSON.stringify(result))
  return decode(path, result.data)
}

async function account() {
  const username = 'desk_' + id().slice(0, 12)
  await call('/auth/register', { method: 'POST', body: { username, password } })
  return call('/auth/login', { method: 'POST', body: { username, password } })
}

const [owner, member, outsider] = await Promise.all([account(), account(), account()])
const as = actor => (path, options = {}) => call(path, { ...options, token: actor.accessToken })
const ownerApi = as(owner)
const memberApi = as(member)
const outsideApi = as(outsider)
const post = body => ({ method: 'POST', body })
const put = body => ({ method: 'PUT', body })
const prefix = '研发验收-' + id().slice(0, 8)
assert.equal(await ownerApi('/desktop/available'), true)
const selfList = await Promise.all(Array.from({ length: 6 }, () => ownerApi('/desktop/self', put())))
const self = selfList[0]
assert(selfList.every(row => row.id === self.id && row.type === 'SELF'))
assert.notEqual((await memberApi('/desktop/self', put())).id, self.id)
await outsideApi('/conversation/' + self.id + '/messages', { status: 403 })
const group = await ownerApi('/group/create', post({ type: 'PUBLIC', name: prefix }))
await ownerApi('/group/invite/' + group.id + '?inviterId=' + owner.userId, post({ userIds: [Number(member.userId)] }))
const ownerConv = await ownerApi('/conversation/group', post({ groupId: group.id }))
const memberConv = await memberApi('/conversation/group', post({ groupId: group.id }))

async function send(client, target, content, type = 'TEXT', meta, attachmentIds) {
  return client('/message/send', post({ conversationId: target.id, content, contentType: type, meta: JSON.stringify(meta || { clientMsgId: id() }), attachmentIds }))
}

const old = await send(ownerApi, ownerConv, 'https://example.invalid/resource', 'FILE',
  { filename: prefix + '-历史.pdf', size: '128', clientMsgId: id() })
const mentioned = await send(ownerApi, ownerConv, prefix + ' @成员', 'TEXT', { atUserIds: [Number(member.userId)] })
const one = await send(ownerApi, ownerConv, prefix + ' 评审通过')
const two = await send(memberApi, memberConv, prefix + ' 下周上线')
await send(ownerApi, ownerConv, '请打开 https://example.invalid/wiki')
await send(ownerApi, self, prefix + ' 私人笔记')
const messageRows = await memberApi('/desktop/search?category=MESSAGE&q=' + encodeURIComponent(prefix))
assert.equal(messageRows.items.filter(row => row.conversationId === String(memberConv.id)).length, 3)
assert.equal((await outsideApi('/desktop/search?category=MESSAGE&q=' + encodeURIComponent(prefix))).items.length, 0)
assert.equal((await ownerApi('/desktop/search?category=MESSAGE&q=' + encodeURIComponent(prefix + ' 私人笔记'))).items.length, 1)
const files = await memberApi('/desktop/search?category=ASSET&kind=FILE&q=' + encodeURIComponent(prefix + '-历史'))
assert.equal(files.items[0].messageId, String(old.id))
assert.equal((await memberApi('/desktop/search?category=ASSET&kind=LINK&conversationId=' + memberConv.id)).items[0].url, 'https://example.invalid/wiki')
const context = await memberApi('/desktop/context/' + memberConv.id + '/' + one.id)
assert(context.messages.some(row => row.id === two.id))
await outsideApi('/desktop/context/' + memberConv.id + '/' + one.id, { status: 403 })

const mention = (await memberApi('/desktop/mentions?handled=false')).find(row => row.messageId === String(mentioned.id))
assert.equal(mention?.conversationId, String(memberConv.id))
await memberApi('/desktop/mentions', { method: 'PATCH', body: { messageIds: [mention.messageId], handled: true } })
assert((await memberApi('/desktop/mentions?handled=true')).some(row => row.messageId === mention.messageId))
await memberApi('/message/send', { ...post({ conversationId: memberConv.id, content: '@全体成员', contentType: 'TEXT',
  meta: JSON.stringify({ atAll: true }) }), status: 403 })

const form = new FormData()
form.append('file', new Blob(['private-' + prefix]), '协作附件.txt')
form.append('conversationId', String(ownerConv.id))
form.append('uploadRequestId', id())
form.append('image', 'false')
const asset = await ownerApi('/desktop/attachments', post(form))
assert.deepEqual(await ownerApi('/desktop/attachments', post(form)), asset)
await ownerApi('/message/send', { ...post({ conversationId: self.id, attachmentIds: [asset.attachmentId],
  contentType: 'FILE', content: '跨会话发送' }), status: 403 })
const sendMeta = { clientMsgId: id() }
const attached = await send(ownerApi, ownerConv, asset.name, 'FILE', sendMeta, [asset.attachmentId])
assert.equal((await send(ownerApi, ownerConv, asset.name, 'FILE', sendMeta, [asset.attachmentId])).id, attached.id)
assert.equal(JSON.parse(attached.meta).managedAttachments[0].id, asset.attachmentId)
const downloadPath = '/desktop/attachments/' + [memberConv.id, attached.id, asset.attachmentId].join('/')
const download = await fetch(api + downloadPath, { headers: { Authorization: 'Bearer ' + member.accessToken } })
assert.equal(download.headers.get('content-type'), 'application/octet-stream')
assert.equal(await download.text(), 'private-' + prefix)
await outsideApi(downloadPath, { status: 403 })

const forward = post({ sourceConversationId: ownerConv.id, targetConversationId: self.id,
  messageIds: [one.id, attached.id], mode: 'MERGED', requestId: id() })
const [copy] = await ownerApi('/desktop/forward', forward)
assert.deepEqual(await ownerApi('/desktop/forward', forward), [copy])
assert((await ownerApi('/desktop/context/' + self.id + '/' + copy)).messages
  .some(row => String(row.id) === copy && JSON.parse(row.meta).forwardItems.length === 2))
await ownerApi('/message/recall/' + attached.id + '?userId=' + owner.userId, put())
await memberApi(downloadPath, { status: 403 })
const forwarded = await fetch(api + '/desktop/attachments/' + [self.id, copy, asset.attachmentId].join('/'),
  { headers: { Authorization: 'Bearer ' + owner.accessToken } })
assert.equal(await forwarded.text(), 'private-' + prefix)

const createReminder = post({ conversationId: memberConv.id, messageId: one.id, dueAt: new Date(Date.now() + 3000).toISOString(), requestId: id() })
const reminder = await memberApi('/desktop/reminders', createReminder)
assert.equal((await memberApi('/desktop/reminders', createReminder)).id, reminder.id)
await outsideApi('/desktop/reminders/' + reminder.id, { status: 404 })
let fired = false
for (let i = 0; i < 18; i++) {
  const row = await memberApi('/desktop/reminders/' + reminder.id)
  if (row.state === 'FIRED') { fired = true; break }
  await new Promise(resolve => setTimeout(resolve, 1000))
}
assert(fired, '提醒未在轮询期内触发')
const notifications = await memberApi('/notification/list/' + member.userId)
const matched = notifications.filter(row => row.type === 'MESSAGE_REMINDER' && String(row.sourceId) === reminder.id)
assert.equal(matched.length, 1)
await outsideApi('/notification/read/' + matched[0].id, put())
assert.equal((await memberApi('/notification/list/' + member.userId)).find(row => row.id === matched[0].id).isRead, 0)
await memberApi('/notification/read/all', put())
assert.equal((await memberApi('/notification/list/' + member.userId)).find(row => row.id === matched[0].id).isRead, 1)
const current = await memberApi('/desktop/reminders/' + reminder.id)
await memberApi('/desktop/reminders/' + reminder.id, { method: 'PATCH', body: { version: current.version, action: 'COMPLETE' } })
await memberApi('/desktop/reminders/' + reminder.id, { method: 'PATCH', body: { version: current.version, action: 'CANCEL' }, status: 409 })

if (process.env.WUJIE_DESKTOP_FAKE_AI === '1') {
  await memberApi('/desktop/summary/' + memberConv.id, { ...put({ enabled: true }), status: 403 })
  await ownerApi('/desktop/summary/' + ownerConv.id, put({ enabled: true }))
  const preview = await memberApi('/desktop/summary/' + memberConv.id)
  assert(preview.enabled && preview.count >= 3)
  const summary = await memberApi('/desktop/summary/' + memberConv.id, post({ hours: 24, limit: 100, anchor: preview.anchor }))
  assert.equal(summary.points.length, 1)
  assert.equal(summary.points[0].citations.length, 1)
  assert.match(summary.points[0].citations[0], /^\d+$/)
}
await memberApi('/group/leave/' + group.id + '?userId=' + member.userId, post({}))
assert.equal((await memberApi('/desktop/search?category=MESSAGE&q=' + encodeURIComponent(prefix))).items.length, 0)
await memberApi('/desktop/context/' + memberConv.id + '/' + one.id, { status: 403 })

console.log('桌面接口验收通过。覆盖权限与离群、旧资料、双向上下文、跨会话附件、转发、提及与提醒。')

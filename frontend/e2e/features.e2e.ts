import { test, expect, type Page } from '@playwright/test'
import CryptoJS from 'crypto-js'
test.skip(process.env.WUJIE_RUN_ISOLATED_HTTP_TESTS !== '1', 'Requires disposable backend and test account')
function decode(value: any) {
 if(typeof value !== 'string')return value
 return JSON.parse(CryptoJS.AES.decrypt(value,CryptoJS.enc.Utf8.parse('wujie-im-aes-256-key-2024-change-in-production'.slice(0,32)),{iv:CryptoJS.enc.Utf8.parse('1234567890123456'),mode:CryptoJS.mode.CBC,padding:CryptoJS.pad.Pkcs7}).toString(CryptoJS.enc.Utf8))
}
test.beforeEach(async ({page}) => {
 await page.goto('/login')
 await page.getByPlaceholder('请输入用户名或邮箱').fill('ui_verifier')
 await page.getByPlaceholder('请输入密码',{exact:true}).fill('IntegrationOnly!123')
 await page.getByRole('button',{name:'登录',exact:true}).click()
 await expect(page).toHaveURL(/conversation/)
})
test('AI details and actions fit desktop and narrow dialogs',async({page},info)=>{
 await page.goto('/admin/ai')
 await page.getByRole('button',{name:'添加配置'}).click()
 const dialog=page.getByRole('dialog')
 await expect(dialog.getByRole('button',{name:'测试',exact:true})).toBeVisible()
 await expect(dialog).toHaveCSS('opacity','1')
 await page.screenshot({path:info.outputPath('ai-desktop.png')})
 await page.setViewportSize({width:480,height:850})
 await expect(dialog).toBeVisible()
 const bounds=await dialog.boundingBox()
 expect(bounds!.width).toBeLessThanOrEqual(480)
 await page.screenshot({path:info.outputPath('ai-narrow.png')})
})
test('chat draft, saved task and global search work',async({page,request},info)=>{
 const token=await page.evaluate(()=>localStorage.getItem('accessToken'))
 const username='e2e_peer_'+Date.now()
 await request.post('http://127.0.0.1:19083/api/auth/register',{data:{username,password:'IntegrationOnly!123'}})
 const peer=await(await request.post('http://127.0.0.1:19083/api/auth/login',{data:{username,password:'IntegrationOnly!123'}})).json()
 const response=await(await request.post('http://127.0.0.1:19083/api/conversation/single',{headers:{Authorization:`Bearer ${token}`},data:{otherUserId:Number(peer.data.userId)}})).json()
 expect(response.code).toBe(200)
 const conv=decode(response.data)
 await request.post('http://127.0.0.1:19083/api/message/send',{headers:{Authorization:`Bearer ${token}`},data:{conversationId:conv.id,content:'验收消息 '+username,contentType:'TEXT',meta:JSON.stringify({clientMsgId:username})}})
 await page.reload()
 await page.locator('.chat-item').filter({hasText:username}).click()
 await expect(page.locator('.text-msg').filter({hasText:'验收消息 '+username})).toBeVisible()
 await page.locator('.md-editor-wrap').click()
 await page.locator('.md-editor').fill('未发送草稿')
 await page.reload()
 await page.locator('.chat-item').filter({hasText:username}).click()
 await expect(page.locator('.md-editor-wrap')).toContainText('未发送草稿')
 await page.locator('.message-row').filter({hasText:'验收消息 '+username}).hover()
 await page.getByRole('button',{name:'待办',exact:true}).click()
 await page.getByTitle('收藏待办').click()
 const saved=page.getByRole('region',{name:'收藏待办',exact:true})
 const task = saved.locator('article').filter({ hasText: username })
 await task.locator('.el-checkbox').click()
 await expect(task.getByRole('checkbox')).toBeChecked()
 await page.locator('.sidebar-nav').getByRole('button',{name:'搜索',exact:true}).click()
 await expect(page.getByRole('dialog',{name:/^搜索(全部)?聊天$/})).toBeVisible()
 if (await page.getByRole('dialog',{name:'搜索聊天',exact:true}).count()) {
   const search=page.getByRole('dialog',{name:'搜索聊天'})
   await search.getByLabel('搜索关键词').fill(username)
   await search.getByRole('button',{name:new RegExp('验收消息 '+username)}).click()
   await expect(search).toBeHidden()
 } else {
   const search=page.getByRole('dialog',{name:'搜索全部聊天'})
   await search.getByPlaceholder('关键词',{exact:true}).fill(username)
   await search.getByRole('button',{name:'搜索',exact:true}).click()
   await expect(search.locator('.search-result')).toHaveCount(1)
   await search.getByRole('button',{name:'定位消息'}).click()
   await expect(search).toBeHidden()
 }
 await page.setViewportSize({width:480,height:850})
 await expect(page.locator('.chat-panel')).toBeVisible()
 await page.screenshot({path:info.outputPath('chat-features.png')})
})

test('personal state imports existing data and syncs after an offline edit', async ({ page, browser, request }) => {
  const token = await page.evaluate(() => localStorage.getItem('accessToken'))
  const username = `sync_peer_${Date.now()}`
  const password = 'IntegrationOnly!123'
  const api = 'http://127.0.0.1:19083/api'
  const headers = { Authorization: `Bearer ${token}` }
  await request.post(`${api}/auth/register`, { data: { username, password } })
  const peer = await (await request.post(`${api}/auth/login`, { data: { username, password } })).json()
  const conversation = decode((await (await request.post(`${api}/conversation/single`, {
    headers, data: { otherUserId: Number(peer.data.userId) }
  })).json()).data)
  const message = decode((await (await request.post(`${api}/message/send`, {
    headers, data: { conversationId: conversation.id, content: `同步消息 ${username}`, contentType: 'TEXT' }
  })).json()).data)
  const endpoint = '**/api/conversation/personal-state/sync'
  async function resumeDevice(devicePage: Page) {
    const synchronized = devicePage.waitForResponse(response => response.url().endsWith('/personal-state/sync') && response.ok())
    await devicePage.bringToFront()
    await devicePage.evaluate(() => window.dispatchEvent(new Event('online')))
    await synchronized
  }
  await page.evaluate(({ conversationId, message }) => {
    const user = localStorage.getItem('userId')
    localStorage.removeItem(`im:chat-state:${user}`)
    localStorage.setItem(`im:conversation:${user}:${conversationId}`, JSON.stringify({ draft: '原有草稿', muted: true }))
    localStorage.setItem(`im:saved:${user}`, JSON.stringify([{
      key: `${conversationId}:${message.id}:true`, conversationId, message, todo: true, done: true
    }]))
  }, { conversationId: conversation.id, message })
  const imported = page.waitForResponse(response => response.url().endsWith('/personal-state/sync') && response.ok())
  await page.reload()
  await imported
  const firstRow = page.locator('.chat-item').filter({ hasText: username })
  await firstRow.click()
  await expect(page.locator('.md-editor')).toHaveValue('原有草稿')

  const device = await browser.newContext()
  try {
    const second = await device.newPage()
    await second.goto('http://localhost:3001/login')
    await second.getByPlaceholder('请输入用户名或邮箱').fill('ui_verifier')
    await second.getByPlaceholder('请输入密码', { exact: true }).fill(password)
    await second.getByRole('button', { name: '登录', exact: true }).click()
    const secondRow = second.locator('.chat-item').filter({ hasText: username })
    await secondRow.click()
    await expect(second.locator('.md-editor')).toHaveValue('原有草稿')
    await secondRow.click({ button: 'right' })
    await expect(second.getByRole('menuitem', { name: '取消免打扰', exact: true })).toBeVisible()
    await second.getByRole('heading', { name: '消息', exact: true }).click()

    await page.route(endpoint, route => route.abort())
    const offline = page.waitForEvent('requestfailed', req => req.url().endsWith('/personal-state/sync'))
    await page.locator('.md-editor').fill('离线修改后的草稿')
    await offline
    const pinned = second.waitForResponse(response => response.url().endsWith('/personal-state/sync') && response.ok())
    await secondRow.click({ button: 'right' })
    await second.getByRole('menuitem', { name: '置顶', exact: true }).click()
    await pinned
    await page.unroute(endpoint)
    await resumeDevice(page)
    await firstRow.click({ button: 'right' })
    await expect(page.getByRole('menuitem', { name: '取消置顶', exact: true })).toBeVisible()
    await page.getByRole('heading', { name: '消息', exact: true }).click()

    await resumeDevice(second)
    await expect(second.locator('.md-editor-wrap')).toContainText('离线修改后的草稿')
    await second.getByTitle('收藏待办').click()
    const saved = second.getByRole('region', { name: '收藏待办', exact: true })
    const task = saved.locator('article').filter({ hasText: username })
    await expect(task.getByRole('checkbox')).toBeChecked()
    const removed = second.waitForResponse(response => {
      if (!response.url().endsWith('/personal-state/sync') || !response.ok()) return false
      const changes = decode(response.request().postDataJSON().data).changes
      return changes.some((change: { operation: string; messageId?: number }) =>
        change.operation === 'REMOVE' && change.messageId === message.id)
    })
    await task.getByRole('button', { name: '移除' }).click()
    const confirmation = decode((await (await removed).json()).data)
    const savedKey = `${conversation.id}:${message.id}:true`
    expect(confirmation.saved.some((item: { key: string }) => item.key === savedKey)).toBe(false)
    await expect.poll(async () => {
      await resumeDevice(page)
      return page.evaluate(key => {
        const snapshot = JSON.parse(localStorage.getItem('im:chat-state:' + localStorage.getItem('userId')) || 'null')
        return snapshot?.saved.some((item: { key: string }) => item.key === key)
      }, savedKey)
    }).toBe(false)
    await page.getByTitle('收藏待办').click()
    await expect(page.getByRole('region', { name: '收藏待办', exact: true }).locator('article').filter({ hasText: username })).toHaveCount(0)
  } finally {
    await device.close()
  }
})

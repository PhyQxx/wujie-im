import { beforeEach, expect, it, vi } from 'vitest'
const mock = vi.hoisted(() => ({ failure: null as any, requestHook: null as any, post: vi.fn(), replay: vi.fn() }))
vi.mock('axios', () => ({ default: { post: mock.post, create: () => Object.assign(mock.replay, {
 interceptors: { request: { use: (fn: any) => { mock.requestHook = fn } }, response: { use: (_: any, fn: any) => { mock.failure = fn } } }
}) } }))
vi.mock('element-plus', () => ({ ElMessage: { error: vi.fn() } }))
vi.mock('../crypto', () => ({ encrypt: (v: string) => `encrypted:${v}`, decrypt: (v: string) => v }))
beforeEach(async () => {
 vi.resetModules(); mock.post.mockReset(); mock.replay.mockReset(); localStorage.clear()
 localStorage.setItem('accessToken','old');localStorage.setItem('refreshToken','refresh')
 await import('../request')
})
it('shares token refresh between concurrent failed requests', async () => {
 let resolve: any
 mock.post.mockReturnValue(new Promise(r => { resolve = r }))
 mock.replay.mockResolvedValue({ code: 200 })
 const first = mock.failure({ response: { status: 401 }, config: { url: '/message/list/1' } })
 const second = mock.failure({ response: { status: 401 }, config: { url: '/conversation/list/1' } })
 expect(mock.post).toHaveBeenCalledTimes(1)
 resolve({ data: { code: 200, data: { accessToken: 'new' } } })
 await Promise.all([first, second])
 expect(localStorage.getItem('accessToken')).toBe('new')
 expect(mock.replay).toHaveBeenCalledTimes(2)
})
it('does not encrypt a retried payload twice', () => {
 const config = { url: '/message/send', method: 'post', headers: {}, data: { content: 'hello' } }
 const first = mock.requestHook(config)
 const payload = JSON.stringify(first.data)
 mock.requestHook(first)
 expect(JSON.stringify(first.data)).toBe(payload)
})

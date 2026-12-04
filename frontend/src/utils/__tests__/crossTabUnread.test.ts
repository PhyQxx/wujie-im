import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

class FakeChannel {
  static instances: FakeChannel[] = []
  static sent: unknown[] = []
  onmessage: ((event: { data: unknown }) => void) | null = null
  closed = false
  constructor(public name: string) {
    FakeChannel.instances.push(this)
  }
  postMessage(data: unknown) {
    FakeChannel.sent.push(data)
  }
  close() {
    this.closed = true
  }
}

type Util = typeof import('@/utils/crossTabUnread')

beforeEach(() => {
  vi.useFakeTimers()
  vi.stubGlobal('BroadcastChannel', FakeChannel)
  FakeChannel.instances = []
  FakeChannel.sent = []
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.useRealTimers()
})

async function loadUtil(): Promise<Util> {
  vi.resetModules()
  return import('@/utils/crossTabUnread')
}

describe('crossTabUnread', () => {
  it('coalesces bursts into one broadcast', async () => {
    const util = await loadUtil()
    const unsub = util.onUnreadChanged(() => {})
    util.notifyUnreadChanged()
    util.notifyUnreadChanged()
    util.notifyUnreadChanged()

    vi.advanceTimersByTime(250)

    expect(FakeChannel.sent).toHaveLength(1)
    unsub()
  })

  it('delivers messages from other tabs to subscribers', async () => {
    const util = await loadUtil()
    const handler = vi.fn()
    const unsub = util.onUnreadChanged(handler)

    const channel = FakeChannel.instances[0]
    channel.onmessage?.({ data: 1 })
    channel.onmessage?.({ data: 2 })

    expect(handler).toHaveBeenCalledTimes(2)
    unsub()
  })

  it('stops delivering after unsubscribe', async () => {
    const util = await loadUtil()
    const handler = vi.fn()
    const unsub = util.onUnreadChanged(handler)
    unsub()

    const channel = FakeChannel.instances[0]
    channel.onmessage?.({ data: 1 })

    expect(handler).not.toHaveBeenCalled()
    expect(channel.closed).toBe(true)
  })

  it('still broadcasts without any local subscriber', async () => {
    const util = await loadUtil()
    util.notifyUnreadChanged()
    vi.advanceTimersByTime(250)

    expect(FakeChannel.sent).toHaveLength(1)
  })

  it('is a safe no-op without BroadcastChannel support', async () => {
    vi.unstubAllGlobals()
    const util = await loadUtil()
    const unsub = util.onUnreadChanged(() => {})

    expect(() => util.notifyUnreadChanged()).not.toThrow()
    expect(FakeChannel.sent).toHaveLength(0)
    expect(() => unsub()).not.toThrow()
  })
})

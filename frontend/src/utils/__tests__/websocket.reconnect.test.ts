import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { WsClient } from '../websocket'

let socketInstances: FakeWebSocket[] = []

class FakeWebSocket {
  static CONNECTING = 0
  static OPEN = 1
  static CLOSING = 2
  static CLOSED = 3
  readyState = FakeWebSocket.CONNECTING
  onopen: (() => void) | null = null
  onmessage: ((event: { data: string }) => void) | null = null
  onerror: ((error: any) => void) | null = null
  onclose: (() => void) | null = null
  sent: string[] = []
  constructor(public url: string) {
    socketInstances.push(this)
  }
  send(data: string) {
    this.sent.push(data)
  }
  close() {
    if (this.readyState === FakeWebSocket.CLOSED) return
    this.readyState = FakeWebSocket.CLOSED
    this.onclose?.()
  }
  serverOpen() {
    this.readyState = FakeWebSocket.OPEN
    this.onopen?.()
  }
  serverMsg(payload: any) {
    this.onmessage?.({ data: JSON.stringify(payload) })
  }
  sentTypes() {
    return this.sent.map(s => JSON.parse(s).type)
  }
}

function newClient() {
  return new WsClient('ws://test/ws')
}

function connectAndAuth(): FakeWebSocket {
  const client = newClient()
  client.connect('rt')
  const socket = socketInstances[0]
  socket.serverOpen()
  socket.serverMsg({ type: 'auth', data: { code: 200 } })
  return socket
}

describe('WsClient 断线自愈', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    vi.stubGlobal('WebSocket', FakeWebSocket)
    socketInstances = []
    localStorage.setItem('userId', '1')
    localStorage.setItem('refreshToken', 'rt')
    localStorage.setItem('accessToken', 'at')
    Object.defineProperty(document, 'visibilityState', { value: 'visible', configurable: true })
    document.dispatchEvent(new Event('visibilitychange'))
  })

  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllGlobals()
    localStorage.clear()
  })

  it('10 秒内未收到认证回包时重建连接', () => {
    const client = newClient()
    client.connect('rt')
    const first = socketInstances[0]
    first.serverOpen()
    expect(first.sentTypes()).toContain('auth')

    vi.advanceTimersByTime(10000)
    expect(first.readyState).toBe(FakeWebSocket.CLOSED)

    vi.advanceTimersByTime(3000)
    expect(socketInstances.length).toBe(2)
    const second = socketInstances[1]
    second.serverOpen()
    expect(second.sentTypes()).toContain('auth')
  })

  it('认证成功后连接保持不重建', () => {
    connectAndAuth()

    vi.advanceTimersByTime(60000)
    expect(socketInstances[0].readyState).toBe(FakeWebSocket.OPEN)
    expect(socketInstances.length).toBe(1)
  })

  it('认证失败时关闭连接并自动重连', () => {
    const client = newClient()
    client.connect('rt')
    const first = socketInstances[0]
    first.serverOpen()
    first.serverMsg({ type: 'auth', data: { code: 401 } })

    expect(first.readyState).toBe(FakeWebSocket.CLOSED)
    vi.advanceTimersByTime(3000)
    expect(socketInstances.length).toBe(2)
    socketInstances[1].serverOpen()
    expect(socketInstances[1].sentTypes()).toContain('auth')
  })

  it('心跳有回包时保持连接', () => {
    const socket = connectAndAuth()

    for (let i = 0; i < 6; i++) {
      vi.advanceTimersByTime(30000)
      socket.serverMsg({ type: 'heartbeat', data: { ts: Date.now() } })
    }
    expect(socket.readyState).toBe(FakeWebSocket.OPEN)
    expect(socketInstances.length).toBe(1)
    expect(socket.sentTypes().filter(t => t === 'heartbeat').length).toBeGreaterThanOrEqual(6)
  })

  it('心跳连续无回包时重建连接', () => {
    connectAndAuth()

    vi.advanceTimersByTime(120000)
    expect(socketInstances[0].readyState).toBe(FakeWebSocket.CLOSED)

    vi.advanceTimersByTime(3000)
    expect(socketInstances.length).toBe(2)
  })

  it('页面回到可见时立即重连，不等待重连定时器', () => {
    const client = newClient()
    client.connect('rt')
    const first = socketInstances[0]
    first.serverOpen()
    first.close()

    document.dispatchEvent(new Event('visibilitychange'))
    expect(socketInstances.length).toBe(2)

    vi.advanceTimersByTime(3000)
    expect(socketInstances.length).toBe(2)
  })

  it('手动关闭后页面可见不重连', () => {
    const client = newClient()
    client.connect('rt')
    socketInstances[0].serverOpen()
    client.close()

    document.dispatchEvent(new Event('visibilitychange'))
    expect(socketInstances.length).toBe(1)
  })

  it('从未连接过时页面可见不触发连接', () => {
    newClient()
    document.dispatchEvent(new Event('visibilitychange'))
    expect(socketInstances.length).toBe(0)
  })
})

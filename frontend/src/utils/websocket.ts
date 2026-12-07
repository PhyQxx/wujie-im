import { ElMessage } from 'element-plus'
import { decrypt } from './crypto'
import type { WsMessage } from '@/types'

const AUTH_WATCHDOG_MS = 10000
const HEARTBEAT_INTERVAL_MS = 30000
const HEARTBEAT_STALE_MS = 90000
const RECONNECT_DELAY_MS = 3000

export class WsClient {
  private ws: WebSocket | null = null
  private url: string
  private handlers: Map<string, Function[]> = new Map()
  private reconnectTimer: number | null = null
  private heartbeatTimer: number | null = null
  private authTimer: number | null = null
  private authenticated = false
  private lastHeartbeatReply = 0
  private manualClose = false
  private everConnected = false

  constructor(url: string) {
    this.url = url
    // 后台标签页定时器被节流时 3 秒重连会被推迟，回到前台立即尝试恢复
    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState !== 'visible' || this.manualClose || !this.everConnected) return
      const state = this.ws?.readyState
      if (state === WebSocket.OPEN || state === WebSocket.CONNECTING) return
      const refreshToken = localStorage.getItem('refreshToken')
      const accessToken = localStorage.getItem('accessToken')
      if (refreshToken || accessToken) this.connect(refreshToken || accessToken!)
    })
  }

  connect(token: string) {
    if (this.ws?.readyState === WebSocket.OPEN || this.ws?.readyState === WebSocket.CONNECTING) return
    this.manualClose = false
    this.everConnected = true
    this.authenticated = false
    this.stopHeartbeat()
    this.stopAuthWatchdog()
    this.ws?.close()
    const socket = new WebSocket(this.url)
    const accountId = localStorage.getItem('userId')
    this.ws = socket
    const isCurrentSocket = () => this.ws === socket && accountId === localStorage.getItem('userId')

    socket.onopen = () => {
      if (!isCurrentSocket()) return
      // 使用 refreshToken 认证（有效期7天），避免 accessToken（15分钟）过期导致 WS 掉线
      const refreshToken = localStorage.getItem('refreshToken')
      this.send({ type: 'auth', token: refreshToken })
      this.startHeartbeat(socket)
      // 认证失败的连接保持 open 却收不到任何推送，超时未认证则重建
      this.authTimer = window.setTimeout(() => {
        if (this.ws === socket && !this.authenticated) socket.close()
      }, AUTH_WATCHDOG_MS)
    }

    socket.onmessage = (event) => {
      if (!isCurrentSocket()) return
      try {
        const raw = JSON.parse(event.data)
        const msg: WsMessage = { type: raw.type, data: raw.data }

        if (msg.type === 'heartbeat') {
          this.lastHeartbeatReply = Date.now()
        }

        // type=message 时 data 字段是加密的，需要解密
        if (msg.type === 'message' && typeof msg.data === 'string') {
          try {
            const decrypted = decrypt(msg.data)
            msg.data = JSON.parse(decrypted)
          } catch (e) {
            console.error('[WS] 解密 message data 失败', e)
          }
        }

        if (msg.type === 'auth') {
          this.stopAuthWatchdog()
          // 认证失败不保留死连接，关闭后走重连流程
          if (raw.data?.code !== 200) {
            socket.close()
            return
          }
          this.authenticated = true
        }

        const handlers = this.handlers.get(msg.type)
        if (handlers) {
          handlers.forEach(h => h(msg.data))
        } else if (msg.type !== 'heartbeat') {
          console.warn('[WS] No handlers for message type:', msg.type)
        }
      } catch (e) {
        console.error('WsMessage parse error', e)
      }
    }

    socket.onerror = (error) => {
      if (!isCurrentSocket()) return
      console.error('WebSocket error', error)
    }

    socket.onclose = () => {
      if (this.ws !== socket) return
      this.authenticated = false
      this.stopHeartbeat()
      this.stopAuthWatchdog()
      if (!this.manualClose) {
        this.scheduleReconnect()
      }
    }
  }

  send(data: any) {
    if (this.ws?.readyState === WebSocket.OPEN) {
      this.ws.send(JSON.stringify(data))
    }
  }

  on(type: string, handler: Function) {
    if (!this.handlers.has(type)) {
      this.handlers.set(type, [])
    }
    this.handlers.get(type)!.push(handler)
  }

  off(type: string, handler: Function) {
    const handlers = this.handlers.get(type)
    if (handlers) {
      const idx = handlers.indexOf(handler)
      if (idx > -1) handlers.splice(idx, 1)
    }
  }

  private startHeartbeat(socket: WebSocket) {
    this.lastHeartbeatReply = Date.now()
    this.heartbeatTimer = window.setInterval(() => {
      this.send({ type: 'heartbeat', ts: Date.now() })
      // 心跳只发不查回包无法发现假死连接（send 可静默成功），超时未收到回包则重建
      if (Date.now() - this.lastHeartbeatReply > HEARTBEAT_STALE_MS && this.ws === socket) {
        socket.close()
      }
    }, HEARTBEAT_INTERVAL_MS)
  }

  private stopHeartbeat() {
    if (this.heartbeatTimer) {
      clearInterval(this.heartbeatTimer)
      this.heartbeatTimer = null
    }
  }

  private stopAuthWatchdog() {
    if (this.authTimer) {
      clearTimeout(this.authTimer)
      this.authTimer = null
    }
  }

  private scheduleReconnect() {
    if (this.reconnectTimer) return
    this.reconnectTimer = window.setTimeout(() => {
      const refreshToken = localStorage.getItem('refreshToken')
      const accessToken = localStorage.getItem('accessToken')
      if (refreshToken || accessToken) {
        this.connect(refreshToken || accessToken!)
      }
      this.reconnectTimer = null
    }, RECONNECT_DELAY_MS)
  }

  close() {
    this.manualClose = true
    this.stopHeartbeat()
    this.stopAuthWatchdog()
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer)
      this.reconnectTimer = null
    }
    this.ws?.close()
    this.ws = null
  }
}

const wsProtocol = location.protocol === 'https:' ? 'wss:' : 'ws:'
export const wsClient = new WsClient(`${wsProtocol}//${location.host}/ws`)

export default wsClient

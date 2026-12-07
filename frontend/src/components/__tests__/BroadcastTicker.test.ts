import { beforeEach, afterEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import type { ChannelSummary, Message } from '@/types'

vi.mock('@/utils/request', () => ({ default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('@/utils/websocket', () => ({
  default: { on: vi.fn(), off: vi.fn(), send: vi.fn(), connect: vi.fn(), close: vi.fn() }
}))

import { useChannelStore } from '@/stores/channel'
import BroadcastTicker from '../BroadcastTicker.vue'

function makeMessage(patch: Partial<Message> & { id: number }): Message {
  return {
    conversationId: 11,
    senderId: 9,
    content: '',
    contentType: 'TEXT',
    status: 'SENT',
    createTime: '2026-12-07T10:00:00',
    ...patch
  } as Message
}

function makeChannel(): ChannelSummary {
  return {
    id: 1, name: '牛马俱乐部', conversationId: 11, type: 'PUBLIC', role: 'OWNER',
    ownerId: 1, memberCount: 3, unreadCount: 0, discussionUnread: 0
  } as ChannelSummary
}

function setupStore(messages: Message[]) {
  const store = useChannelStore()
  store.channels = [makeChannel()]
  store.currentChannelId = 1
  if (messages.length) store.broadcastMessages[1] = messages
  return store
}

beforeEach(() => {
  setActivePinia(createPinia())
  localStorage.clear()
  localStorage.setItem('userId', '1')
  vi.useFakeTimers()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('频道广播悬浮条', () => {
  it('没有广播时悬浮条不渲染', () => {
    setupStore([])
    const wrapper = mount(BroadcastTicker)
    expect(wrapper.find('.broadcast-ticker').exists()).toBe(false)
  })

  it('展示最近一条广播的文本内容', () => {
    setupStore([
      makeMessage({ id: 100, content: '明天团建' }),
      makeMessage({ id: 101, content: '下午三点开会' }),
    ])
    const wrapper = mount(BroadcastTicker)
    expect(wrapper.find('.broadcast-ticker').exists()).toBe(true)
    expect(wrapper.find('.ticker-text').text()).toBe('下午三点开会')
  })

  it('每 4 秒轮播切换到下一条并循环', async () => {
    setupStore([
      makeMessage({ id: 100, content: '明天团建' }),
      makeMessage({ id: 101, content: '下午三点开会' }),
    ])
    const wrapper = mount(BroadcastTicker)
    expect(wrapper.find('.ticker-text').text()).toBe('下午三点开会')
    vi.advanceTimersByTime(4000)
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.ticker-text').text()).toBe('明天团建')
    vi.advanceTimersByTime(4000)
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.ticker-text').text()).toBe('下午三点开会')
  })

  it('系统消息与已撤回消息不参与轮播', async () => {
    setupStore([
      makeMessage({ id: 99, content: 'alice 加入了频道', contentType: 'SYSTEM' }),
      makeMessage({ id: 100, content: '明天团建' }),
    ])
    const wrapper = mount(BroadcastTicker)
    expect(wrapper.find('.ticker-text').text()).toBe('明天团建')
    vi.advanceTimersByTime(12000)
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.ticker-text').text()).toBe('明天团建')
  })

  it.each([
    ['IMAGE', '[图片]'],
    ['FILE', '[文件]'],
    ['CODE', '[代码]'],
    ['STICKER', '[贴纸]'],
  ])('富内容广播 %s 显示占位前缀', (contentType, placeholder) => {
    setupStore([makeMessage({ id: 100, contentType: contentType as Message['contentType'], content: '附件.zip' })])
    const wrapper = mount(BroadcastTicker)
    expect(wrapper.find('.ticker-text').text()).toBe(placeholder)
  })

  it('点击悬浮条打开广播抽屉', async () => {
    const store = setupStore([makeMessage({ id: 100, content: '明天团建' })])
    const wrapper = mount(BroadcastTicker)
    await wrapper.find('.broadcast-ticker').trigger('click')
    expect(store.broadcastDrawerOpen).toBe(true)
  })

  it('鼠标悬停暂停轮播，移开后恢复', async () => {
    setupStore([
      makeMessage({ id: 100, content: '明天团建' }),
      makeMessage({ id: 101, content: '下午三点开会' }),
    ])
    const wrapper = mount(BroadcastTicker)
    await wrapper.find('.broadcast-ticker').trigger('mouseenter')
    vi.advanceTimersByTime(12000)
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.ticker-text').text()).toBe('下午三点开会')
    await wrapper.find('.broadcast-ticker').trigger('mouseleave')
    vi.advanceTimersByTime(4000)
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.ticker-text').text()).toBe('明天团建')
  })

  it('切换频道后轮播新频道的广播', async () => {
    const store = setupStore([makeMessage({ id: 100, content: 'A 频道广播' })])
    const wrapper = mount(BroadcastTicker)
    expect(wrapper.find('.ticker-text').text()).toBe('A 频道广播')
    store.channels = [{
      id: 2, name: 'B', conversationId: 12, type: 'PUBLIC', role: 'OWNER',
      ownerId: 1, memberCount: 1, unreadCount: 0, discussionUnread: 0
    } as ChannelSummary]
    store.broadcastMessages[2] = [makeMessage({ id: 200, conversationId: 12, content: 'B 频道广播' })]
    store.currentChannelId = 2
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.ticker-text').text()).toBe('B 频道广播')
  })
})

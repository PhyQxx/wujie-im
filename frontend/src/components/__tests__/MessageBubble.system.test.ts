import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import type { Message } from '@/types'
import { ElPopoverStub } from '../../test/stubs'

vi.mock('vue-router', () => ({ useRouter: () => ({ push: vi.fn() }) }))
vi.mock('@/utils/request', () => ({ default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('@/utils/websocket', () => ({
  default: { on: vi.fn(), off: vi.fn(), send: vi.fn(), connect: vi.fn(), close: vi.fn() }
}))

import MessageBubble from '../MessageBubble.vue'

function makeMessage(patch: Partial<Message> = {}): Message {
  return {
    id: 1001,
    conversationId: 101,
    senderId: 1,
    senderName: '林频道主',
    content: 'alice 加入了频道',
    contentType: 'SYSTEM',
    status: 'SENT',
    stream: 'BROADCAST',
    createTime: '2026-12-07T10:30:00',
    readCount: 2,
    ...patch
  }
}

beforeEach(() => {
  setActivePinia(createPinia())
  localStorage.clear()
  localStorage.setItem('userId', '1')
})

describe('MessageBubble system notification rendering', () => {
  it.each([
    { label: '频道主视角广播流', isMine: true, stream: 'BROADCAST' as const },
    { label: '普通成员视角广播流', isMine: false, stream: 'BROADCAST' as const },
    { label: '频道主视角讨论流', isMine: true, stream: 'DISCUSSION' as const },
    { label: '普通成员视角讨论流', isMine: false, stream: 'DISCUSSION' as const }
  ])('$label 下系统消息居中无头像/昵称/操作条/已读数', ({ isMine, stream }) => {
    const wrapper = mount(MessageBubble, {
      props: {
        message: makeMessage({ stream }),
        isMine,
        stream,
        canReact: true,
        canEdit: true,
        canModerate: true,
        canPin: true,
        canReport: true,
        canOpenTopic: true
      },
      global: { stubs: { 'el-dialog': true, 'el-popover': ElPopoverStub, 'el-image': true, 'el-button': true, 'el-select': true, 'el-option': true, 'router-link': true } }
    })

    const root = wrapper.find('.message-row')
    expect(root.classes()).toContain('system')
    expect(root.classes()).not.toContain('outgoing')
    expect(root.classes()).not.toContain('incoming')
    expect(wrapper.find('.system-notice').exists()).toBe(true)
    expect(wrapper.find('.system-badge').text()).toBe('系统')
    expect(wrapper.find('.system-content').text()).toBe('alice 加入了频道')
    expect(wrapper.find('.msg-avatar').exists()).toBe(false)
    expect(wrapper.find('.msg-sender').exists()).toBe(false)
    expect(wrapper.find('.msg-bubble').exists()).toBe(false)
    expect(wrapper.find('.msg-actions').exists()).toBe(false)
    expect(wrapper.find('.touch-actions').exists()).toBe(false)
    expect(wrapper.find('.stream-meta').exists()).toBe(false)
    expect(wrapper.find('.status-icon').exists()).toBe(false)
  })

  it('兼容存量历史加入消息（大小写与无 senderName）及离开/移除等同类系统提示', () => {
    for (const patch of [
      { contentType: 'system' as any, senderName: undefined, content: 'legacy_user 加入了频道' },
      { contentType: 'SYSTEM' as const, senderName: undefined, content: 'bob 退出了频道' },
      { contentType: 'SYSTEM' as const, senderName: '管理员', content: 'charlie 已被移出频道' }
    ]) {
      const wrapper = mount(MessageBubble, {
        props: { message: makeMessage(patch), isMine: true, stream: 'BROADCAST', canModerate: true, canReact: true },
        global: { stubs: { 'el-dialog': true, 'el-popover': ElPopoverStub, 'el-image': true, 'el-button': true, 'el-select': true, 'el-option': true, 'router-link': true } }
      })
      expect(wrapper.find('.message-row.system').exists()).toBe(true)
      expect(wrapper.find('.system-content').text()).toBe(patch.content)
      expect(wrapper.find('.msg-avatar').exists()).toBe(false)
      expect(wrapper.find('.msg-actions').exists()).toBe(false)
    }
  })

  it('普通文本消息仍正常渲染头像、气泡、时间、已读数与悬浮操作条', () => {
    const wrapper = mount(MessageBubble, {
      props: {
        message: makeMessage({ contentType: 'TEXT', content: '这是一条普通广播', senderName: '林频道主', readCount: 3 }),
        isMine: false,
        stream: 'BROADCAST',
        canReact: true,
        canPin: true,
        canReport: true,
        canOpenTopic: true
      },
      global: { stubs: { 'el-dialog': true, 'el-popover': ElPopoverStub, 'el-image': true, 'el-button': true, 'el-select': true, 'el-option': true, 'router-link': true } }
    })

    expect(wrapper.find('.message-row.incoming').exists()).toBe(true)
    expect(wrapper.find('.message-row.system').exists()).toBe(false)
    expect(wrapper.find('.msg-avatar').exists()).toBe(true)
    expect(wrapper.find('.msg-sender').text()).toContain('林频道主')
    expect(wrapper.find('.msg-bubble').text()).toContain('这是一条普通广播')
    expect(wrapper.find('.msg-actions').exists()).toBe(true)
    expect(wrapper.find('.read-count').text()).toBe('3 人已读')
  })
})

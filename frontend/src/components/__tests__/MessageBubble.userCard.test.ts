import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import type { Message } from '@/types'
import { ElButtonStub, ElPopoverStub, ElTagStub } from '../../test/stubs'

const { pushMock } = vi.hoisted(() => ({ pushMock: vi.fn() }))
vi.mock('vue-router', () => ({ useRouter: () => ({ push: pushMock }) }))
vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), patch: vi.fn(), delete: vi.fn() }
}))
vi.mock('@/utils/websocket', () => ({
  default: { on: vi.fn(), off: vi.fn(), send: vi.fn(), connect: vi.fn(), close: vi.fn() }
}))

import MessageBubble from '../MessageBubble.vue'

function makeMessage(patch: Partial<Message> = {}): Message {
  return {
    id: 1001,
    conversationId: 101,
    senderId: 42,
    senderName: '王小明',
    content: '大家好',
    contentType: 'TEXT',
    status: 'SENT',
    createTime: '2026-12-07T10:30:00',
    ...patch
  }
}

const globalStubs = {
  'el-popover': ElPopoverStub, 'el-dialog': true, 'el-image': true, 'el-button': ElButtonStub,
  'el-select': true, 'el-option': true, 'el-tag': ElTagStub, 'router-link': true
}

beforeEach(() => {
  setActivePinia(createPinia())
  localStorage.clear()
  localStorage.setItem('userId', '1')
})

describe('MessageBubble 头像资料卡', () => {
  it('他人消息：点击头像弹出资料卡并显示昵称与发私信按钮', async () => {
    const wrapper = mount(MessageBubble, {
      props: { message: makeMessage(), isMine: false },
      global: { stubs: globalStubs }
    })
    expect(wrapper.find('.user-card').exists()).toBe(false)
    await wrapper.find('.msg-avatar').trigger('click')
    expect(wrapper.find('.user-card').exists()).toBe(true)
    expect(wrapper.find('.user-card-name').text()).toContain('王小明')
    expect(wrapper.find('.user-card-chat').text()).toContain('发私信')
  })

  it('本人消息：点击头像不弹资料卡', async () => {
    const wrapper = mount(MessageBubble, {
      props: { message: makeMessage({ senderName: undefined }), isMine: true },
      global: { stubs: globalStubs }
    })
    await wrapper.find('.msg-avatar').trigger('click')
    expect(wrapper.find('.user-card').exists()).toBe(false)
  })

  it('AI/机器人消息：资料卡带机器人徽标', async () => {
    const wrapper = mount(MessageBubble, {
      props: { message: makeMessage({ contentType: 'AI', senderName: '小助手', content: '在的' }), isMine: false },
      global: { stubs: globalStubs }
    })
    await wrapper.find('.msg-avatar').trigger('click')
    expect(wrapper.find('.user-card').text()).toContain('机器人')
  })

  it('历史消息缺 senderName 时，资料卡按群成员表兜底显示昵称', async () => {
    const { useConversationStore } = await import('@/stores/conversation')
    const { useGroupStore } = await import('@/stores/group')
    const conversationStore = useConversationStore()
    conversationStore.currentConversation = {
      id: 101, type: 'GROUP', typeId: 55, userId: 1, visibility: 'OPEN'
    } as any
    const groupStore = useGroupStore()
    groupStore.membersGroupId = 55
    groupStore.members = [{ userId: 42, role: 'MEMBER', user: { id: 42, username: 'wangxiao', nickname: '王小明' } }] as any

    const wrapper = mount(MessageBubble, {
      props: { message: makeMessage({ senderName: undefined }), isMine: false },
      global: { stubs: globalStubs }
    })
    await wrapper.find('.msg-avatar').trigger('click')
    expect(wrapper.find('.user-card-name').text()).toContain('王小明')
  })

  it('频道历史消息缺 senderName 时，资料卡按频道成员表兜底显示昵称', async () => {
    const { useChannelStore } = await import('@/stores/channel')
    const channelStore = useChannelStore()
    channelStore.currentChannelId = 5
    channelStore.channels = [{ id: 5, conversationId: 101, name: '测试频道' }] as any
    channelStore.members = [
      { userId: 42, role: 'MEMBER', userRole: 'MEMBER', username: 'wangxiao', nickname: '王小明' }
    ] as any

    const wrapper = mount(MessageBubble, {
      props: {
        message: makeMessage({ senderName: undefined, stream: 'DISCUSSION' }),
        isMine: false, stream: 'DISCUSSION', channelConversationId: 101
      },
      global: { stubs: globalStubs }
    })
    await wrapper.find('.msg-avatar').trigger('click')
    expect(wrapper.find('.user-card-name').text()).toContain('王小明')
  })

  it('历史消息行挂在其他成员会话下时，群聊资料卡仍按成员表兜底', async () => {
    const { useConversationStore } = await import('@/stores/conversation')
    const { useGroupStore } = await import('@/stores/group')
    const conversationStore = useConversationStore()
    // 当前查看的会话是 74（我的群会话行），消息行持久化在发送者的会话行 75 下
    conversationStore.currentConversation = {
      id: 74, type: 'GROUP', typeId: 7, userId: 1, visibility: 'OPEN'
    } as any
    const groupStore = useGroupStore()
    groupStore.membersGroupId = 7
    groupStore.members = [{ userId: 32, role: 'MEMBER', user: { id: 32, username: 'xiaoming', nickname: '小明测试' } }] as any

    const wrapper = mount(MessageBubble, {
      props: { message: makeMessage({ conversationId: 75, senderId: 32, senderName: undefined }), isMine: false },
      global: { stubs: globalStubs }
    })
    await wrapper.find('.msg-avatar').trigger('click')
    expect(wrapper.find('.user-card-name').text()).toContain('小明测试')
  })

  it('单聊历史消息行挂在对方会话下时，资料卡仍显示对方昵称', async () => {
    const { useConversationStore } = await import('@/stores/conversation')
    const conversationStore = useConversationStore()
    conversationStore.currentConversation = {
      id: 88, type: 'SINGLE', typeId: 42, userId: 1, visibility: 'OPEN',
      targetUser: { id: 42, username: 'wangxiao', nickname: '王小明', avatar: '' }
    } as any

    const wrapper = mount(MessageBubble, {
      props: { message: makeMessage({ conversationId: 89, senderName: undefined }), isMine: false },
      global: { stubs: globalStubs }
    })
    await wrapper.find('.msg-avatar').trigger('click')
    expect(wrapper.find('.user-card-name').text()).toContain('王小明')
  })

  it('单聊会话中，对方头像资料卡不显示发私信按钮', async () => {
    const { useConversationStore } = await import('@/stores/conversation')
    const conversationStore = useConversationStore()
    conversationStore.currentConversation = {
      id: 88, type: 'SINGLE', typeId: 42, userId: 1, visibility: 'OPEN',
      targetUser: { id: 42, username: 'wangxiao', nickname: '王小明', avatar: '' }
    } as any

    const wrapper = mount(MessageBubble, {
      props: { message: makeMessage({ conversationId: 89, senderName: undefined }), isMine: false },
      global: { stubs: globalStubs }
    })
    await wrapper.find('.msg-avatar').trigger('click')
    expect(wrapper.find('.user-card').exists()).toBe(true)
    expect(wrapper.find('.user-card-name').text()).toContain('王小明')
    expect(wrapper.find('.user-card-chat').exists()).toBe(false)
  })

  it('频道消息行挂在其他成员会话下时，资料卡仍按频道成员表兜底', async () => {
    const { useChannelStore } = await import('@/stores/channel')
    const channelStore = useChannelStore()
    channelStore.currentChannelId = 5
    channelStore.channels = [{ id: 5, conversationId: 101, name: '测试频道' }] as any
    channelStore.members = [
      { userId: 42, role: 'MEMBER', userRole: 'MEMBER', username: 'wangxiao', nickname: '王小明' }
    ] as any

    const wrapper = mount(MessageBubble, {
      props: {
        message: makeMessage({ conversationId: 999, senderName: undefined, stream: 'DISCUSSION' }),
        isMine: false, stream: 'DISCUSSION', channelConversationId: 101
      },
      global: { stubs: globalStubs }
    })
    await wrapper.find('.msg-avatar').trigger('click')
    expect(wrapper.find('.user-card-name').text()).toContain('王小明')
  })
})

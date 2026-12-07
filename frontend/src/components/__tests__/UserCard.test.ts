import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import type { Conversation } from '@/types'
import { ElButtonStub, ElPopoverStub, ElTagStub } from '../../test/stubs'

const { pushMock } = vi.hoisted(() => ({ pushMock: vi.fn() }))
vi.mock('vue-router', () => ({ useRouter: () => ({ push: pushMock }) }))
vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), patch: vi.fn(), delete: vi.fn() }
}))
vi.mock('@/utils/websocket', () => ({
  default: { on: vi.fn(), off: vi.fn(), send: vi.fn(), connect: vi.fn(), close: vi.fn() }
}))

import request from '@/utils/request'
import { useConversationStore } from '@/stores/conversation'
import UserCard from '../UserCard.vue'

function makeConversation(patch: Partial<Conversation> = {}): Conversation {
  return {
    id: 999, type: 'SINGLE', typeId: 42, userId: 1, visibility: 'OPEN', unreadCount: 0, ...patch
  } as Conversation
}

beforeEach(() => {
  setActivePinia(createPinia())
  localStorage.clear()
  localStorage.setItem('userId', '1')
  pushMock.mockClear()
  vi.mocked(request.get).mockReset()
  vi.mocked(request.post).mockReset()
})

function mountCard(props: Record<string, unknown> = {}) {
  return mount(UserCard, {
    props: { userId: 42, name: '王小明', avatar: '', robot: false, disabled: false, ...props },
    slots: { default: '<button class="ref-btn">打开</button>' },
    global: { stubs: { 'el-popover': ElPopoverStub, 'el-tag': ElTagStub, 'el-button': ElButtonStub } }
  })
}

describe('UserCard 资料卡', () => {
  it('点击头像引用打开资料卡，展示昵称与发私信按钮', async () => {
    const wrapper = mountCard()
    expect(wrapper.find('.user-card').exists()).toBe(false)
    await wrapper.find('.ref-btn').trigger('click')
    expect(wrapper.find('.user-card').exists()).toBe(true)
    expect(wrapper.find('.user-card-name').text()).toBe('王小明')
    expect(wrapper.find('.user-card-chat').text()).toContain('发私信')
  })

  it('机器人资料卡带机器人徽标，非机器人不带', async () => {
    const wrapper = mountCard({ robot: true, name: '小助手' })
    await wrapper.find('.ref-btn').trigger('click')
    expect(wrapper.find('.user-card-name').text()).toBe('小助手')
    expect(wrapper.find('.user-card').text()).toContain('机器人')

    const plain = mountCard()
    await plain.find('.ref-btn').trigger('click')
    expect(plain.find('.user-card').text()).not.toContain('机器人')
  })

  it('点击发私信创建单聊、设为当前会话并跳转消息页', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ data: makeConversation() })
    const wrapper = mountCard()
    await wrapper.find('.ref-btn').trigger('click')
    await wrapper.find('.user-card-chat').trigger('click')
    await flushPromises()

    expect(request.post).toHaveBeenCalledWith('/conversation/single',
      { userId: '1', otherUserId: 42 }, { accountId: '1' })
    const store = useConversationStore()
    expect(store.currentConversation?.id).toBe(999)
    expect(pushMock).toHaveBeenCalledWith('/conversation')
  })

  it('对方关闭私聊开关（403）时保持原视图，不跳转、不设当前会话', async () => {
    vi.mocked(request.post).mockRejectedValueOnce({ code: 403, msg: '对方不允许发起新的私聊' })
    const wrapper = mountCard()
    await wrapper.find('.ref-btn').trigger('click')
    await wrapper.find('.user-card-chat').trigger('click')
    await flushPromises()

    expect(pushMock).not.toHaveBeenCalled()
    expect(useConversationStore().currentConversation).toBeNull()
  })

  it('hideChat 时资料卡不显示发私信按钮', async () => {
    const wrapper = mountCard({ hideChat: true })
    await wrapper.find('.ref-btn').trigger('click')
    expect(wrapper.find('.user-card').exists()).toBe(true)
    expect(wrapper.find('.user-card-name').text()).toBe('王小明')
    expect(wrapper.find('.user-card-chat').exists()).toBe(false)
  })

  it('disabled 时不弹出资料卡', async () => {
    const wrapper = mountCard({ disabled: true })
    await wrapper.find('.ref-btn').trigger('click')
    expect(wrapper.find('.user-card').exists()).toBe(false)
  })
})

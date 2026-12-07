import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { ElButtonStub, ElPopoverStub, ElTagStub } from '../../test/stubs'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), patch: vi.fn(), delete: vi.fn() }
}))
vi.mock('@/utils/websocket', () => ({
  default: { on: vi.fn(), off: vi.fn(), send: vi.fn(), connect: vi.fn(), close: vi.fn() }
}))
vi.mock('vue-router', () => ({ useRouter: () => ({ push: vi.fn() }) }))

import request from '@/utils/request'
import { useChannelStore } from '@/stores/channel'
import ChannelMemberList from '../ChannelMemberList.vue'

const members = [
  { id: 1, userId: 2, role: 'MEMBER', userRole: 'MEMBER', username: 'wangxiao', nickname: '王小明', avatar: '' },
  { id: 2, userId: 3, role: 'MEMBER', userRole: 'ROBOT', username: 'botx', nickname: '小助手', avatar: '' },
  { id: 3, userId: 1, role: 'MEMBER', userRole: 'MEMBER', username: 'me', nickname: '我自己', avatar: '' }
]

const globalStubs = {
  'el-popover': ElPopoverStub, 'el-tag': ElTagStub, 'el-button': ElButtonStub,
  'el-dropdown': true, 'el-dropdown-menu': true, 'el-dropdown-item': true
}

beforeEach(() => {
  setActivePinia(createPinia())
  localStorage.clear()
  localStorage.setItem('userId', '1')
  vi.mocked(request.get).mockReset()
})

async function mountPanel() {
  const channelStore = useChannelStore()
  channelStore.currentChannelId = 5
  channelStore.channels = [{ id: 5, name: '测试频道', role: 'MEMBER' }] as any
  const wrapper = mount(ChannelMemberList, { global: { stubs: globalStubs } })
  await flushPromises()
  return wrapper
}

describe('ChannelMemberList 头像资料卡', () => {
  it('成员头像可点击弹出资料卡，机器人带徽标，本人头像无卡片', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ data: members })
    const wrapper = await mountPanel()
    const avatars = wrapper.findAll('.member-avatar')
    expect(avatars.length).toBe(3)

    await avatars[0].trigger('click')
    expect(wrapper.find('.user-card').text()).toContain('王小明')
    expect(wrapper.find('.user-card-chat').exists()).toBe(true)
  })

  it('机器人成员资料卡带机器人徽标', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ data: members })
    const wrapper = await mountPanel()
    await wrapper.findAll('.member-avatar')[1].trigger('click')
    expect(wrapper.find('.user-card').text()).toContain('机器人')
  })

  it('本人成员头像点击不弹资料卡', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ data: members })
    const wrapper = await mountPanel()
    await wrapper.findAll('.member-avatar')[2].trigger('click')
    expect(wrapper.find('.user-card').exists()).toBe(false)
  })
})

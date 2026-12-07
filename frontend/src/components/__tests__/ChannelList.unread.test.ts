import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { ElIcon, ElTag } from 'element-plus'
import type { ChannelSummary } from '@/types'

vi.mock('vue-router', () => ({ useRouter: () => ({ push: vi.fn() }) }))
vi.mock('@/utils/request', () => ({ default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('@/utils/websocket', () => ({
  default: { on: vi.fn(), off: vi.fn(), send: vi.fn(), connect: vi.fn(), close: vi.fn() }
}))
vi.mock('../ChannelReports.vue', () => ({ default: { name: 'ChannelReports', template: '<span />' } }))
vi.mock('../AvatarImage.vue', () => ({ default: { name: 'AvatarImage', template: '<span class="avatar-stub"><slot /></span>' } }))

import { useChannelStore } from '@/stores/channel'
import ChannelList from '../ChannelList.vue'
import { UNREAD_DISPLAY_MAX } from '@/utils/tabTitle'

function makeChannel(patch: Partial<ChannelSummary> = {}): ChannelSummary {
  return {
    id: 1,
    name: '牛马俱乐部',
    type: 'PUBLIC',
    role: 'OWNER',
    ownerId: 1,
    memberCount: 3,
    unreadCount: 0,
    discussionUnread: 0,
    conversationId: 11,
    ...patch
  }
}

function mountList(channels: ChannelSummary[]) {
  const store = useChannelStore()
  store.channels = channels
  return mount(ChannelList, {
    global: { components: { ElIcon, ElTag } }
  })
}

beforeEach(() => {
  setActivePinia(createPinia())
  localStorage.clear()
  localStorage.setItem('userId', '1')
})

describe('频道列表项分流未读角标', () => {
  it('广播与讨论未读分别显示为两个并排角标', () => {
    const wrapper = mountList([makeChannel({ unreadCount: 3, discussionUnread: 2 })])
    const broadcast = wrapper.find('.badge-broadcast')
    const discussion = wrapper.find('.badge-discussion')
    expect(broadcast.exists()).toBe(true)
    expect(broadcast.text()).toBe('3')
    expect(discussion.exists()).toBe(true)
    expect(discussion.text()).toBe('2')
  })

  it('仅广播未读时只显示广播角标', () => {
    const wrapper = mountList([makeChannel({ unreadCount: 5, discussionUnread: 0 })])
    expect(wrapper.find('.badge-broadcast').exists()).toBe(true)
    expect(wrapper.find('.badge-broadcast').text()).toBe('5')
    expect(wrapper.find('.badge-discussion').exists()).toBe(false)
  })

  it('仅讨论未读时只显示讨论角标', () => {
    const wrapper = mountList([makeChannel({ unreadCount: 0, discussionUnread: 4 })])
    expect(wrapper.find('.badge-discussion').exists()).toBe(true)
    expect(wrapper.find('.badge-discussion').text()).toBe('4')
    expect(wrapper.find('.badge-broadcast').exists()).toBe(false)
  })

  it('无未读时不显示任何角标', () => {
    const wrapper = mountList([makeChannel({ unreadCount: 0, discussionUnread: 0 })])
    expect(wrapper.find('.badge-broadcast').exists()).toBe(false)
    expect(wrapper.find('.badge-discussion').exists()).toBe(false)
  })

  it('未读超过显示上限时两个角标都封顶为 99+', () => {
    const wrapper = mountList([
      makeChannel({ id: 1, unreadCount: UNREAD_DISPLAY_MAX + 1, discussionUnread: UNREAD_DISPLAY_MAX + 1 })
    ])
    expect(wrapper.find('.badge-broadcast').text()).toBe(`${UNREAD_DISPLAY_MAX}+`)
    expect(wrapper.find('.badge-discussion').text()).toBe(`${UNREAD_DISPLAY_MAX}+`)
  })
})

import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { ElButtonStub, ElPopoverStub, ElTagStub } from '../../test/stubs'

const { pushMock } = vi.hoisted(() => ({ pushMock: vi.fn() }))
vi.mock('vue-router', () => ({
  useRoute: () => ({ params: { id: '1' } }),
  useRouter: () => ({ push: pushMock })
}))
vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), patch: vi.fn(), delete: vi.fn() }
}))
vi.mock('@/utils/websocket', () => ({
  default: { on: vi.fn(), off: vi.fn(), send: vi.fn(), connect: vi.fn(), close: vi.fn() }
}))

import request from '@/utils/request'
import { useUserStore } from '@/stores/user'
import GroupDetail from '../GroupDetail.vue'

const members = [
  { userId: 2, role: 'OWNER', muted: false, joinTime: '', user: { id: 2, username: 'zhangsan', nickname: '张三', avatar: '', role: 'USER' } },
  { userId: 3, role: 'MEMBER', muted: false, joinTime: '', user: { id: 3, username: 'botx', nickname: '小助手', avatar: '', role: 'ROBOT' } },
  { userId: 1, role: 'MEMBER', muted: false, joinTime: '', user: { id: 1, username: 'me', nickname: '我自己', avatar: '', role: 'USER' } }
]

const globalStubs = {
  'el-popover': ElPopoverStub, 'el-tag': ElTagStub, 'el-button': ElButtonStub,
  'el-dialog': true, 'el-select': true, 'el-option': true, 'el-input': true,
  'el-switch': true, 'el-avatar': true, 'el-alert': true, AvatarUpload: true, 'router-link': true
}

beforeEach(() => {
  setActivePinia(createPinia())
  localStorage.clear()
  localStorage.setItem('userId', '1')
  vi.mocked(request.get).mockImplementation((url: string) => {
    if (url.startsWith('/group/list/')) {
      return Promise.resolve({ data: [{ id: 1, name: '测试群', ownerId: 2, type: 'PUBLIC', needAudit: 0, announcement: '', createTime: '2026-12-01T00:00:00' }] })
    }
    if (url.startsWith('/group/members/')) return Promise.resolve({ data: members })
    return Promise.resolve({ data: [] })
  })
})

async function mountDetail() {
  const userStore = useUserStore()
  userStore.currentUser = { id: 1, username: 'me' } as any
  const wrapper = mount(GroupDetail, { global: { stubs: globalStubs } })
  await flushPromises()
  return wrapper
}

describe('GroupDetail 成员头像资料卡', () => {
  it('成员列表点击他人头像弹出资料卡', async () => {
    const wrapper = await mountDetail()
    const avatars = wrapper.findAll('.member-list .member-avatar')
    expect(avatars.length).toBe(3)

    await avatars[0].trigger('click')
    expect(wrapper.find('.user-card').text()).toContain('张三')
    expect(wrapper.find('.user-card-chat').exists()).toBe(true)
  })

  it('机器人成员资料卡带机器人徽标', async () => {
    const wrapper = await mountDetail()
    await wrapper.findAll('.member-list .member-avatar')[1].trigger('click')
    expect(wrapper.find('.user-card').text()).toContain('机器人')
  })

  it('本人头像点击不弹资料卡', async () => {
    const wrapper = await mountDetail()
    await wrapper.findAll('.member-list .member-avatar')[2].trigger('click')
    expect(wrapper.find('.user-card').exists()).toBe(false)
  })

  it('成员管理页签头像同样支持资料卡', async () => {
    const wrapper = await mountDetail()
    const manageTab = wrapper.findAll('.tabs .tab').find(t => t.text() === '成员管理')
    await manageTab?.trigger('click')
    await flushPromises()

    const manageAvatars = wrapper.findAll('.member-manage-list .member-avatar')
    expect(manageAvatars.length).toBe(3)
    await manageAvatars[0].trigger('click')
    expect(wrapper.find('.user-card').text()).toContain('张三')
  })
})

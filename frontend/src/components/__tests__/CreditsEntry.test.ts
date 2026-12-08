import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import type { CreditOverview } from '@/api/growth'

const available = vi.fn()
const overview = vi.fn()

vi.mock('@/api/growth', async () => {
  const actual = await vi.importActual<typeof import('@/api/growth')>('@/api/growth')
  return {
    ...actual,
    growthApi: { available: () => available(), overview: () => overview() }
  }
})

import CreditsEntry from '../CreditsEntry.vue'

function makeOverview(patch: Partial<CreditOverview> = {}): CreditOverview {
  return {
    balance: '12',
    serverTime: '2026-12-08T10:00:00+08:00',
    checkin: { signDate: '2026-12-08', done: false, credit: 2, endsAt: '2026-12-09T00:00:00+08:00' },
    tasks: [
      {
        key: 'DAILY_AI_CHAT', periodStart: '2026-12-08', endsAt: '2026-12-09T00:00:00+08:00',
        target: 3, progress: 0, credit: 5, state: 'IN_PROGRESS'
      },
      {
        key: 'WEEKLY_CHECKIN', periodStart: '2026-12-07', endsAt: '2026-12-14T00:00:00+08:00',
        target: 5, progress: 1, credit: 10, state: 'IN_PROGRESS'
      }
    ],
    ...patch
  }
}

// 组件在 window 上挂全局事件监听，逐个卸载避免用例之间互相干扰
const mounted: ReturnType<typeof mount>[] = []

function mountEntry() {
  const wrapper = mount(CreditsEntry, {
    global: { stubs: { RouterLink: { props: ['to'], template: '<a class="router-stub"><slot /></a>' } } }
  })
  mounted.push(wrapper)
  return wrapper
}

beforeEach(() => {
  available.mockReset()
  overview.mockReset()
  available.mockResolvedValue({ data: true })
})

afterEach(() => {
  while (mounted.length) mounted.pop()?.unmount()
})

describe('侧边栏成长入口', () => {
  it('成长体系关闭时不渲染任何入口', async () => {
    available.mockResolvedValue({ data: false })
    const wrapper = mountEntry()
    await flushPromises()
    expect(wrapper.find('.credits-entry').exists()).toBe(false)
    expect(overview).not.toHaveBeenCalled()
  })

  it('未签到时显示可得额度并高亮', async () => {
    overview.mockResolvedValue({ data: makeOverview() })
    const wrapper = mountEntry()
    await flushPromises()
    const checkin = wrapper.get('[data-test="entry-checkin"]')
    expect(checkin.text()).toContain('每日签到')
    expect(checkin.get('.credits-item-state').text()).toBe('+2')
    expect(checkin.get('.credits-item-state').classes()).toContain('active')
  })

  it('已签到时提示已签到且不再高亮', async () => {
    overview.mockResolvedValue({ data: makeOverview({ checkin: { signDate: '2026-12-08', done: true, credit: 2, endsAt: '2026-12-09T00:00:00+08:00' } }) })
    const wrapper = mountEntry()
    await flushPromises()
    const checkin = wrapper.get('[data-test="entry-checkin"]')
    expect(checkin.get('.credits-item-state').text()).toBe('已签到')
    expect(checkin.get('.credits-item-state').classes()).not.toContain('active')
  })

  it('存在可领取任务时显示领取入口与数量角标', async () => {
    const base = makeOverview()
    base.tasks[0].state = 'CLAIMABLE'
    overview.mockResolvedValue({ data: base })
    const wrapper = mountEntry()
    await flushPromises()
    const claim = wrapper.get('[data-test="entry-claim"]')
    expect(claim.text()).toContain('领取奖励')
    expect(claim.get('.credits-item-state').text()).toBe('1')
    expect(claim.get('.credits-item-state').classes()).toContain('badge')
  })

  it('没有可领取任务时不显示领取入口', async () => {
    const base = makeOverview()
    base.tasks[1].state = 'CLAIMED'
    overview.mockResolvedValue({ data: base })
    const wrapper = mountEntry()
    await flushPromises()
    expect(wrapper.find('[data-test="entry-claim"]').exists()).toBe(false)
  })

  it('概览请求失败时保持隐藏', async () => {
    overview.mockRejectedValue(new Error('403'))
    const wrapper = mountEntry()
    await flushPromises()
    expect(wrapper.find('.credits-entry').exists()).toBe(false)
  })

  it('签到变更事件触发重新拉取', async () => {
    overview.mockResolvedValue({ data: makeOverview() })
    const wrapper = mountEntry()
    await flushPromises()
    expect(overview).toHaveBeenCalledTimes(1)
    window.dispatchEvent(new Event('wujie:credits-changed'))
    await flushPromises()
    expect(overview).toHaveBeenCalledTimes(2)
  })
})

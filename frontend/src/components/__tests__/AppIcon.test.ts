import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import AppIcon from '../AppIcon.vue'
import { iconShapes } from '../appIcons'

describe('AppIcon', () => {
  it('渲染对应图标的形状', () => {
    const wrapper = mount(AppIcon, { props: { name: 'robot' } })
    expect(wrapper.find('svg').attributes('viewBox')).toBe('0 0 24 24')
    expect(wrapper.find('svg').attributes('width')).toBe('18')
    expect(wrapper.html()).toContain('fill="#4F46E5"')
    expect(wrapper.findAll('rect').length).toBe(iconShapes.robot.filter(s => s.startsWith('<rect')).length)
  })

  it('size 属性控制宽高', () => {
    const wrapper = mount(AppIcon, { props: { name: 'chat', size: 56 } })
    expect(wrapper.find('svg').attributes('width')).toBe('56')
    expect(wrapper.find('svg').attributes('height')).toBe('56')
  })

  it('隐藏于辅助技术', () => {
    const wrapper = mount(AppIcon, { props: { name: 'notice' } })
    expect(wrapper.find('svg').attributes('aria-hidden')).toBe('true')
  })
})

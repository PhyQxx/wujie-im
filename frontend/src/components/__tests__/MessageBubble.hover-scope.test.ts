import { describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'

const source = readFileSync(join(import.meta.dirname, '../MessageBubble.vue'), 'utf-8')

describe('消息操作条悬浮显示范围', () => {
  it('悬浮整行不再显示操作条（头像/时间/状态/未读区域不触发）', () => {
    expect(source).not.toMatch(/\.message-row:hover \.msg-actions/)
  })

  it('悬浮气泡显示操作条，且鼠标移入操作条自身时保持显示', () => {
    expect(source).toMatch(/\.msg-bubble:hover ~ \.msg-actions/)
    expect(source).toMatch(/\.msg-actions:hover/)
  })

  it('键盘聚焦仍可显示操作条（可达性不回退）', () => {
    expect(source).toMatch(/\.message-row:focus-within \.msg-actions/)
  })

  it('操作条内容变化时的重定位条件与显示条件一致（气泡悬浮或键盘聚焦）', () => {
    expect(source).toMatch(/messageBubble\.value\?\.matches\(':hover'\)/)
    expect(source).not.toMatch(/matches\(':hover, :focus-within'\)/)
  })
})

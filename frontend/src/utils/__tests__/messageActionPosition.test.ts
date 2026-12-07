import { describe, expect, it } from 'vitest'
import { computeActionPosition, type ActionPositionResult, type ActionRect, type ActionSize } from '../messageActionPosition'

function rectOf(result: ActionPositionResult, bar: ActionSize, measureWrapped?: (maxW: number) => ActionSize): ActionRect {
  const size = result.wrap && result.maxWidth && measureWrapped ? measureWrapped(result.maxWidth) : bar
  return {
    left: result.left,
    top: result.top,
    right: result.left + size.width,
    bottom: result.top + size.height
  }
}

function assertDisjoint(a: ActionRect, b: ActionRect) {
  const separated = a.right <= b.left || a.left >= b.right || a.bottom <= b.top || a.top >= b.bottom
  expect(separated, `Expected toolbar ${JSON.stringify(a)} not to overlap body ${JSON.stringify(b)}`).toBe(true)
}

function fakeMeasureWrapped(totalWidth: number, rowHeight = 33, buttonWidth = 28) {
  return (maxWidth: number): ActionSize => {
    const buttonsPerRow = Math.max(1, Math.floor((maxWidth - 6) / buttonWidth))
    const totalButtons = Math.ceil(totalWidth / buttonWidth)
    const rows = Math.ceil(totalButtons / buttonsPerRow)
    const width = Math.min(totalWidth, buttonsPerRow * buttonWidth + 6)
    return { width, height: rows * rowHeight }
  }
}

describe('computeActionPosition', () => {
  const frame: ActionRect = { left: 400, top: 120, right: 1260, bottom: 780 }

  it('places toolbar beside a short incoming message without overlapping body', () => {
    const body: ActionRect = { left: 452, top: 240, right: 560, bottom: 300 }
    const bar: ActionSize = { width: 280, height: 33 }
    const res = computeActionPosition({
      frame, body, bubble: { top: 256, bottom: 288, height: 32 }, bar, isMine: false
    })
    expect(res.placement).toBe('beside')
    expect(res.wrap).toBe(false)
    const r = rectOf(res, bar)
    assertDisjoint(r, body)
    expect(r.left).toBeGreaterThanOrEqual(body.right + 6)
    expect(r.right).toBeLessThanOrEqual(frame.right - 6)
  })

  it('places toolbar beside a short outgoing message without overlapping body', () => {
    const body: ActionRect = { left: 1050, top: 240, right: 1210, bottom: 300 }
    const bar: ActionSize = { width: 310, height: 33 }
    const res = computeActionPosition({
      frame, body, bubble: { top: 240, bottom: 276, height: 36 }, bar, isMine: true
    })
    expect(res.placement).toBe('beside')
    const r = rectOf(res, bar)
    assertDisjoint(r, body)
    expect(r.right).toBeLessThanOrEqual(body.left - 6)
    expect(r.left).toBeGreaterThanOrEqual(frame.left + 6)
  })

  it('places toolbar above a long message when side room is insufficient and top has room', () => {
    const body: ActionRect = { left: 620, top: 320, right: 1210, bottom: 420 }
    const bar: ActionSize = { width: 310, height: 33 }
    const res = computeActionPosition({
      frame, body, bubble: { top: 320, bottom: 390, height: 70 }, bar, isMine: true
    })
    expect(res.placement).toBe('above')
    const r = rectOf(res, bar)
    assertDisjoint(r, body)
    expect(r.bottom).toBeLessThanOrEqual(body.top - 6)
    expect(r.top).toBeGreaterThanOrEqual(frame.top + 6)
  })

  it('places toolbar below the first long message at the top of viewport instead of overlapping', () => {
    const body: ActionRect = { left: 620, top: 136, right: 1210, bottom: 230 }
    const bar: ActionSize = { width: 310, height: 33 }
    const res = computeActionPosition({
      frame, body, bubble: { top: 136, bottom: 200, height: 64 }, bar, isMine: true
    })
    expect(res.placement).toBe('below')
    const r = rectOf(res, bar)
    assertDisjoint(r, body)
    expect(r.top).toBeGreaterThanOrEqual(body.bottom + 6)
    expect(r.bottom).toBeLessThanOrEqual(frame.bottom - 6)
  })

  it('wraps toolbar inside a narrow viewport when buttons exceed frame width', () => {
    const narrowFrame: ActionRect = { left: 0, top: 100, right: 260, bottom: 700 }
    const body: ActionRect = { left: 50, top: 240, right: 244, bottom: 340 }
    const bar: ActionSize = { width: 310, height: 33 }
    const measure = fakeMeasureWrapped(310)
    const res = computeActionPosition({
      frame: narrowFrame, body, bubble: { top: 240, bottom: 310, height: 70 }, bar, isMine: true,
      measureWrapped: measure
    })
    expect(res.placement).toBe('above')
    expect(res.wrap).toBe(true)
    const r = rectOf(res, bar, measure)
    assertDisjoint(r, body)
    expect(r.left).toBeGreaterThanOrEqual(narrowFrame.left + 6)
    expect(r.right).toBeLessThanOrEqual(narrowFrame.right - 6)
    expect(r.bottom).toBeLessThanOrEqual(body.top - 6)
  })

  it('wraps toolbar beside a viewport-tall wide desktop message instead of clamping onto content', () => {
    const body: ActionRect = { left: 620, top: 110, right: 1210, bottom: 790 }
    const bar: ActionSize = { width: 310, height: 33 }
    const measure = fakeMeasureWrapped(310)
    const res = computeActionPosition({
      frame, body, bubble: { top: 110, bottom: 760, height: 650 }, bar, isMine: true,
      measureWrapped: measure
    })
    expect(res.placement).toBe('beside-wrapped')
    expect(res.wrap).toBe(true)
    const r = rectOf(res, bar, measure)
    assertDisjoint(r, body)
    expect(r.left).toBeGreaterThanOrEqual(frame.left + 6)
    expect(r.right).toBeLessThanOrEqual(body.left - 6)
    expect(r.top).toBeGreaterThanOrEqual(frame.top + 6)
    expect(r.bottom).toBeLessThanOrEqual(frame.bottom - 6)
  })

  it('never clamps toolbar onto content even for a viewport-tall message on a narrow screen', () => {
    const narrowFrame: ActionRect = { left: 0, top: 100, right: 375, bottom: 700 }
    const body: ActionRect = { left: 36, top: 90, right: 339, bottom: 720 }
    const bar: ActionSize = { width: 310, height: 33 }
    const measure = fakeMeasureWrapped(310)
    const res = computeActionPosition({
      frame: narrowFrame, body, bubble: { top: 90, bottom: 700, height: 610 }, bar, isMine: true,
      measureWrapped: measure
    })
    const r = rectOf(res, bar, measure)
    assertDisjoint(r, body)
  })
})

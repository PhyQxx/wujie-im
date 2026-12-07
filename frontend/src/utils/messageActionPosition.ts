export interface ActionRect {
  left: number
  top: number
  right: number
  bottom: number
}

export interface ActionSize {
  width: number
  height: number
}

export interface ActionPositionInput {
  frame: ActionRect
  body: ActionRect
  bubble: Pick<ActionRect, 'top' | 'bottom'> & { height: number }
  bar: ActionSize
  isMine: boolean
  gap?: number
  measureWrapped?: (maxWidth: number) => ActionSize
}

export interface ActionPositionResult {
  left: number
  top: number
  placement: 'beside' | 'above' | 'below' | 'beside-wrapped'
  wrap: boolean
  maxWidth?: number
}

const MIN_WRAPPED_SIDE_WIDTH = 64

function clamp(value: number, min: number, max: number) {
  if (max < min) return min
  return Math.max(min, Math.min(value, max))
}

export function computeActionPosition(input: ActionPositionInput): ActionPositionResult {
  const { frame, body, bubble, bar, isMine, measureWrapped } = input
  const gap = input.gap ?? 6
  const frameWidth = frame.right - frame.left
  const frameHeight = frame.bottom - frame.top

  // 1. Single-row beside the message body (strictly outside [body.left, body.right])
  const sideRoom = isMine ? body.left - frame.left : frame.right - body.right
  if (sideRoom >= bar.width + gap * 2) {
    const left = isMine ? body.left - bar.width - gap : body.right + gap
    const idealTop = bubble.top + Math.max(0, (Math.min(bubble.height, 36) - bar.height) / 2)
    const top = clamp(idealTop, frame.top + gap, frame.bottom - bar.height - gap)
    return { left, top, placement: 'beside', wrap: false }
  }

  // Measure horizontal fit for above/below placement (wrap only if wider than frame)
  const maxHorizontal = Math.max(40, frameWidth - gap * 2)
  let hBar = bar
  let hWrap = false
  let hMaxWidth: number | undefined
  if (bar.width > maxHorizontal && measureWrapped) {
    hBar = measureWrapped(maxHorizontal)
    hWrap = true
    hMaxWidth = maxHorizontal
  }

  const roomAbove = body.top - frame.top
  const roomBelow = frame.bottom - body.bottom
  const alignLeft = (width: number) => {
    const ideal = isMine ? body.right - width : body.left
    return clamp(ideal, frame.left + gap, frame.right - width - gap)
  }

  // 2. Above the message body with breathing margin (preferred over below)
  if (roomAbove >= hBar.height + gap * 2) {
    return {
      left: alignLeft(hBar.width),
      top: body.top - hBar.height - gap,
      placement: 'above',
      wrap: hWrap,
      maxWidth: hMaxWidth
    }
  }

  // 3. Below the message body with breathing margin (e.g. first message at top of viewport)
  if (roomBelow >= hBar.height + gap * 2) {
    return {
      left: alignLeft(hBar.width),
      top: body.bottom + gap,
      placement: 'below',
      wrap: hWrap,
      maxWidth: hMaxWidth
    }
  }

  // 4. Tight fit above or below inside viewport (at least gap from body, still within frame)
  if (roomAbove >= hBar.height + gap) {
    return {
      left: alignLeft(hBar.width),
      top: body.top - hBar.height - gap,
      placement: 'above',
      wrap: hWrap,
      maxWidth: hMaxWidth
    }
  }
  if (roomBelow >= hBar.height + gap) {
    return {
      left: alignLeft(hBar.width),
      top: body.bottom + gap,
      placement: 'below',
      wrap: hWrap,
      maxWidth: hMaxWidth
    }
  }

  // 5. Wrapped beside the message body (e.g. viewport-tall wide message on desktop)
  if (measureWrapped && sideRoom >= MIN_WRAPPED_SIDE_WIDTH + gap * 2) {
    const sideMaxWidth = sideRoom - gap * 2
    const wrapped = measureWrapped(sideMaxWidth)
    if (wrapped.width <= sideMaxWidth + 1 && wrapped.height <= frameHeight - gap * 2) {
      const left = isMine ? body.left - wrapped.width - gap : body.right + gap
      const visibleAnchor = clamp(bubble.top, frame.top + gap, frame.bottom - wrapped.height - gap)
      return {
        left,
        top: visibleAnchor,
        placement: 'beside-wrapped',
        wrap: true,
        maxWidth: sideMaxWidth
      }
    }
  }

  // 6. Guaranteed non-overlapping fallback: never clamp into [body.top, body.bottom]
  const preferAbove = roomAbove >= roomBelow
  return {
    left: alignLeft(hBar.width),
    top: preferAbove ? body.top - hBar.height - gap : body.bottom + gap,
    placement: preferAbove ? 'above' : 'below',
    wrap: hWrap,
    maxWidth: hMaxWidth
  }
}

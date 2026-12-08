// 無界 IM 自绘彩色图标集 —— 圆角双色面性，24×24 viewBox
// 与应用主色一致的靛蓝主色 + 浅靛蓝辅形 + 琥珀/绿/红语义点缀
const P = '#4F46E5'
const L = '#C7D2FE'
const LL = '#E0E7FF'
const A = '#F59E0B'
const G = '#10B981'
const R = '#EF4444'
const W = '#FFFFFF'

const rr = (x: number, y: number, w: number, h: number, r: number, fill: string, extra = '') =>
  `<rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${Math.min(r, w / 2, h / 2)}" fill="${fill}" ${extra}/>`
const c = (cx: number, cy: number, r: number, fill: string, extra = '') =>
  `<circle cx="${cx}" cy="${cy}" r="${r}" fill="${fill}" ${extra}/>`
const pth = (d: string, fill: string, extra = '') => `<path d="${d}" fill="${fill}" ${extra}/>`
const stk = (d: string, stroke: string, w: number, extra = '') =>
  `<path d="${d}" fill="none" stroke="${stroke}" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round" ${extra}/>`

const star = (cx: number, cy: number, outer: number, inner: number, n: number, rot = -90) => {
  let d = ''
  for (let i = 0; i < n * 2; i++) {
    const r = i % 2 === 0 ? outer : inner
    const a = ((rot + (i * 180) / n) * Math.PI) / 180
    d += (i === 0 ? 'M' : 'L') + (cx + r * Math.cos(a)).toFixed(2) + ' ' + (cy + r * Math.sin(a)).toFixed(2)
  }
  return d + 'Z'
}

const sparkle = (cx: number, cy: number, r: number, ratio = 0.28) => {
  const pts: [number, number, number, number][] = []
  for (let i = 0; i < 4; i++) {
    const a = ((-90 + i * 90) * Math.PI) / 180
    const ax = ((-45 + i * 90) * Math.PI) / 180
    pts.push([cx + r * Math.cos(a), cy + r * Math.sin(a), cx + r * ratio * Math.cos(ax), cy + r * ratio * Math.sin(ax)])
  }
  let d = ''
  pts.forEach(([x, y, mx, my], i) => {
    d += (i === 0 ? `M${x.toFixed(2)} ${y.toFixed(2)}` : '') + ` Q${mx.toFixed(2)} ${my.toFixed(2)} ` +
      pts[(i + 1) % 4].slice(0, 2).map(v => v.toFixed(2)).join(' ')
  })
  return d + 'Z'
}

const gear = (cx: number, cy: number, toothR: number, bodyR: number) => {
  let s = ''
  for (let i = 0; i < 8; i++) {
    s += `<rect x="${cx - 1.3}" y="${cy - toothR}" width="2.6" height="${toothR - bodyR + 1.4}" rx="1.2" fill="${P}" transform="rotate(${i * 45} ${cx} ${cy})"/>`
  }
  s += c(cx, cy, bodyR, P)
  return s
}

export const iconShapes = {
  // —— 设置导航 ——
  profile: [
    rr(4.5, 14, 15, 7, 3.5, L),
    c(12, 8.75, 3.75, P),
    rr(8.25, 14.6, 7.5, 5.8, 2.9, P),
  ],
  security: [
    stk('M8.2 11V8a3.8 3.8 0 0 1 7.6 0v3', P, 2.2),
    rr(5.5, 10.5, 13, 9.5, 2.8, P),
    c(12, 14.6, 1.7, W),
    rr(11.2, 14.6, 1.6, 3.2, 0.8, W),
  ],
  notification: [
    pth('M12 3.2c-3.4 0-6.1 2.7-6.1 6.1v3.1l-1.6 2.8c-.5.9.1 2 1.1 2h13.2c1 0 1.6-1.1 1.1-2l-1.6-2.8V9.3c0-3.4-2.7-6.1-6.1-6.1Z', P),
    pth('M9.7 19.6a2.4 2.4 0 0 0 4.6 0Z', A),
    c(17.8, 5.6, 2.1, A, ' stroke="#fff" stroke-width="1.2"'),
  ],
  privacy: [
    pth('M12 2.8 19 5.4v5.1c0 4.7-2.9 8.6-7 10-4.1-1.4-7-5.3-7-10V5.4L12 2.8Z', P),
    stk('M8.8 11.9l2.3 2.3 4.3-4.6', W, 2.1),
  ],
  saved: [
    pth(star(12, 12.6, 8.6, 4.3, 5), A),
    pth(star(12, 12.6, 5.2, 2.6, 5), W, ' opacity="0.35"'),
  ],
  'ai-credits': [
    pth(sparkle(11, 12.6, 7.6, 0.3), P),
    pth(sparkle(17.6, 5.9, 3.4, 0.3), A),
  ],
  invitations: [
    c(9, 8.4, 3.2, P),
    rr(3.5, 14.4, 11, 6.2, 3, L),
    rr(15.2, 15.4, 5.8, 2.4, 1.2, G),
    rr(16.9, 13.7, 2.4, 5.8, 1.2, G),
  ],
  'sticker-market': [
    stk('M9 8.4V6.6a3 3 0 0 1 6 0v1.8', L, 2.2),
    rr(4.6, 7.8, 14.8, 12.8, 3.2, P),
    c(9.8, 13.2, 1.15, W),
    c(14.2, 13.2, 1.15, W),
    stk('M9.7 16.1c.7 1.1 1.5 1.6 2.3 1.6s1.6-.5 2.3-1.6', W, 1.5),
  ],
  'sticker-studio': [
    c(12, 12, 8.7, P),
    c(16.1, 15.9, 2.3, W),
    c(9.2, 9.2, 1.35, LL),
    c(14.6, 8.6, 1.35, A),
    c(8.2, 14.2, 1.35, G),
  ],
  about: [
    c(12, 12, 8.7, P),
    c(12, 7.9, 1.35, W),
    rr(11.1, 10.4, 1.8, 6.4, 0.9, W),
  ],
  logout: [
    rr(4, 4.5, 9.5, 15, 2.8, L),
    stk('M13.5 12h6.3', R, 2.2),
    stk('M17.6 9.4 20.2 12l-2.6 2.6', R, 2.2),
    rr(6.5, 11.1, 1.7, 1.8, 0.85, W),
  ],
  // —— 公告 / 通知 ——
  megaphone: [
    rr(2.8, 9.6, 2.6, 4.8, 1.3, L),
    pth('M5.6 9.4 15.3 4.7c1.3-.6 2.7.4 2.7 1.7v11.2c0 1.3-1.4 2.3-2.7 1.7L5.6 14.6V9.4Z', P),
    stk('M20.4 9.2c1 .8 1.5 1.7 1.5 2.8s-.5 2-1.5 2.8', A, 1.9),
    stk('M5.6 14.6v3.2a1.6 1.6 0 0 0 1.6 1.6h1.2', P, 1.9),
  ],
  notice: [
    rr(4.8, 4.2, 14.4, 17, 2.6, P),
    rr(8.8, 2.6, 6.4, 3.6, 1.4, L),
    rr(8, 9.8, 8, 1.7, 0.85, LL),
    rr(8, 13.2, 8, 1.7, 0.85, LL),
    rr(8, 16.6, 5.4, 1.7, 0.85, LL),
  ],
  'user-plus': [
    c(9, 8.4, 3.2, P),
    rr(3.5, 14.4, 11, 6.2, 3, L),
    rr(15.2, 15.4, 5.8, 2.4, 1.2, G),
    rr(16.9, 13.7, 2.4, 5.8, 1.2, G),
  ],
  'users-group': [
    c(16, 8.2, 2.7, L),
    rr(12.8, 13.4, 7.4, 6.2, 2.8, L),
    c(9, 9, 3.4, P),
    rr(3.4, 14.6, 11.2, 6.4, 3, P),
  ],
  chat: [
    rr(3.4, 4.4, 17.2, 12.6, 3.6, P),
    pth('M7.4 16.6 5 19.4c-.6.7-1.6.3-1.6-.7v-2.4', P),
    c(8.6, 10.7, 1.2, W),
    c(12, 10.7, 1.2, W),
    c(15.4, 10.7, 1.2, W),
  ],
  file: [
    pth('M6.4 4.2c0-.7.5-1.2 1.2-1.2h6.2l4.8 4.8v12c0 .7-.5 1.2-1.2 1.2H7.6c-.7 0-1.2-.5-1.2-1.2V4.2Z', LL),
    pth('M13.8 3l4.8 4.8h-3.6c-.7 0-1.2-.5-1.2-1.2V3Z', P),
    rr(9, 13, 6.6, 1.7, 0.85, P),
    rr(9, 16.2, 4.6, 1.7, 0.85, P),
  ],
  robot: [
    rr(11.25, 2.6, 1.5, 3.2, 0.75, P),
    c(12, 3, 1.3, A, ' stroke="#fff" stroke-width="0.8"'),
    rr(2.4, 9.8, 2, 4.2, 1, L),
    rr(19.6, 9.8, 2, 4.2, 1, L),
    rr(4.4, 5.6, 15.2, 11.6, 3.6, P),
    c(9.4, 10.8, 1.45, W),
    c(14.6, 10.8, 1.45, W),
    rr(9.2, 13.8, 5.6, 1.5, 0.75, W),
  ],
  cog: [
    gear(12, 12, 9.4, 6.4),
    c(12, 12, 2.7, W),
  ],
  // —— 侧边栏成长入口 ——
  checkin: [
    rr(3.8, 5.6, 16.4, 14.6, 3.2, L),
    rr(3.8, 5.6, 16.4, 4.8, 2.4, P),
    rr(7.4, 3.4, 2.2, 4.6, 1.1, P),
    rr(14.4, 3.4, 2.2, 4.6, 1.1, P),
    stk('M8.7 14.2l2.5 2.5 4.4-4.9', G, 2.2),
  ],
  gift: [
    rr(3.6, 9.4, 16.8, 10.8, 2.4, L),
    rr(3.6, 9.4, 16.8, 3.4, 1.7, P),
    rr(10.7, 9.4, 2.6, 10.8, 1.3, P),
    c(9.3, 6.7, 2.6, A),
    c(9.3, 6.7, 1.1, W),
    c(14.7, 6.7, 2.6, A),
    c(14.7, 6.7, 1.1, W),
  ],
} satisfies Record<string, string[]>

export type IconName = keyof typeof iconShapes

export function iconSvg(name: IconName): string {
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">${iconShapes[name].join('')}</svg>`
}

import request from '@/utils/request'
import type { AxiosRequestConfig } from 'axios'

export const stickerCategories = [
  ['ANIMALS', '动物萌宠'], ['LIFE', '日常生活'], ['MOOD', '情绪表达'], ['COMMUNITY', '社区创作']
] as const
export const stickerSource: Record<string, string> = { OPEN_SOURCE: '开源精选', OFFICIAL: '官方自制', COMMUNITY: '社区投稿' }
export const stickerStatus: Record<string, string> = {
  DRAFT: '草稿', PENDING: '待审核', APPROVED: '已通过', CHANGES: '需修改',
  HIDDEN: '未发布', LIVE: '已上架', UNLISTED: '已下架', BLOCKED: '违规停用'
}

export interface StickerTile { id: number; label: string; blocked: boolean }
export interface StickerPack {
  id: number; versionId: number; version: number; title: string; description: string; author: string
  category: string; source: string; license: string; visibility: string; featuredRank: number
  publishedAt: string; count: number; cover: StickerTile | null; items: StickerTile[]; installed: boolean
}
export interface StickerLibrary { revision: number; packs: StickerPack[]; personal: StickerTile[]; recent: StickerTile[] }
export interface StickerPackRecord {
  id: number; ownerId: number | null; source: string; visibility: string; currentVersionId: number | null
  featuredRank: number; revision: number; publishedAt: string | null
}
export interface StickerVersion {
  id: number; number: number; title: string; description: string; category: string; author: string
  rightsKind: string; license: string; rights: boolean; proofAssetId: number | null
  coverPosition: number; state: string; note: string; submittedAt: string | null
}
export interface StickerItem { id: number; assetId: number; position: number; label: string; blocked: boolean }
export interface StickerWork { pack: StickerPackRecord; version: StickerVersion; items: StickerItem[] }
export interface StickerDraft {
  revision: number; title: string; description: string; category: string; author: string; rightsKind: string
  license: string; rights: boolean; proofAssetId: number | null; coverPosition: number
  items: { assetId: number; label: string }[]
}
export interface StickerAvailability {
  enabled: boolean; submissions: boolean; sending: boolean
  moderation: { permissions: string[]; canGrant: boolean; publishing: boolean }
}
export interface StickerReport {
  id: number; reporterId: number; targetKind: string; targetId: number; packId: number | null; assetId: number | null
  reason: string; detail: string; status: string; resolution: string; createdAt: string
}
export interface StickerEvent {
  id: number; actorId: number | null; packId: number | null; versionId: number | null
  action: string; previousState: string | null; nextState: string | null; note: string; createdAt: string
}

const config = (params?: object): AxiosRequestConfig => ({ params, silent: true, accountId: localStorage.getItem('userId') || undefined })
const base = '/stickers'
const moderation = base + '/moderation'
const get = async <T>(path: string, params?: object): Promise<T> => (await request.get<T>(path, config(params))).data
const post = async <T>(path: string, body?: object): Promise<T> => (await request.post<T>(path, body, config())).data
const put = async <T>(path: string, body?: object): Promise<T> => (await request.put<T>(path, body, config())).data
const remove = (path: string) => request.delete(path, config())
const patch = async <T>(path: string, body: object): Promise<T> => (await request.patch<T>(path, body, config())).data

export const stickerApi = {
  available: () => get<StickerAvailability>(base + '/available'),
  market: (params: { category?: string; q?: string; sort: string; cursor?: string }) =>
    get<{ packs: StickerPack[]; nextCursor: string | null }>(base + '/market', params),
  pack: (id: number) => get<StickerPack>(base + '/market/' + id),
  library: () => get<StickerLibrary>(base + '/me'),
  install: (id: number) => put(base + '/me/packs/' + id),
  removePack: (id: number) => remove(base + '/me/packs/' + id),
  order: (revision: number, packIds: number[]) => patch(base + '/me/packs/order', { revision, packIds }),
  upload: (file: Blob, name = 'sticker.png') => {
    const data = new FormData()
    data.append('file', file, name)
    return post<{ id: number }>(base + '/assets', data)
  },
  personalSource: (id: number) => get<{ id: number }>(base + '/me/items/' + id + '/source'),
  personal: (assetId: number, label: string, existing?: number) => existing
    ? put<StickerTile>(base + '/me/items/' + existing, { assetId, label })
    : post<StickerTile>(base + '/me/items', { assetId, label }),
  removePersonal: (id: number) => remove(base + '/me/items/' + id),
  works: (before?: number) => get<StickerWork[]>(base + '/works', { before }),
  work: (id: number) => get<StickerWork>(base + '/works/' + id),
  create: () => post<StickerWork>(base + '/works'),
  save: (id: number, draft: StickerDraft) => patch<StickerWork>(base + '/works/' + id, draft),
  submit: (id: number, revision: number) => post<StickerWork>(base + '/works/' + id + '/submit', { revision }),
  withdraw: (id: number, revision: number) => post<StickerWork>(base + '/works/' + id + '/withdraw', { revision }),
  revise: (id: number, revision: number) => post<StickerWork>(base + '/works/' + id + '/revise', { revision }),
  reportPack: (id: number, input: { reason: string; detail: string }) => post(base + '/market/' + id + '/reports', input),
  reportMessage: (conversation: number, message: number, ordinal: number, input: { reason: string; detail: string }) =>
    post(base + '/messages/' + conversation + '/' + message + '/reports?ordinal=' + ordinal, input),
  queue: (state: string, q: string, before?: number) => get<StickerWork[]>(moderation + '/packs', { state, q, before }),
  released: (pack: number) => get<StickerWork>(moderation + '/packs/' + pack),
  reviseOfficial: (pack: number, revision: number) => post<StickerWork>(moderation + '/packs/' + pack + '/revise', {revision}),
  moderationDetail: (pack: number, version: number) => get<StickerWork>(moderation + '/packs/' + pack + '/versions/' + version),
  versions: (pack: number) => get<StickerVersion[]>(moderation + '/packs/' + pack + '/versions'),
  command: (pack: number, input: { revision: number; versionId: number; action: string; note: string; requestKey: string; rank?: number }) =>
    post(moderation + '/packs/' + pack + '/commands', input),
  createOfficial: () => post<StickerWork>(moderation + '/official'),
  imports: () => get<{ key: string; title: string; count: number }[]>(moderation + '/imports'),
  importPack: (key: string) => post<StickerWork>(moderation + '/imports/' + key),
  reports: (closed: boolean, before?: number) => get<StickerReport[]>(moderation + '/reports', { closed, before }),
  resolveReport: (id: number, note: string) => post(moderation + '/reports/' + id + '/resolve', { note }),
  moderateAsset: (id: number, blocked: boolean, note: string) => put(moderation + '/assets/' + id + '/moderation', { blocked, note }),
  audit: (before?: number, pack?: number) => get<StickerEvent[]>(moderation + '/audit', { before, pack }),
  grants: (id: number) => get<string[]>(moderation + '/grants/' + id),
  grant: (id: number, permission: string, enabled: boolean) => put(moderation + '/grants/' + id, { permission, enabled }),
  tileImage: (id: number, thumb = true) => base + '/items/' + id + '/image?thumb=' + thumb,
  image: (id: number, thumb = false) => base + '/assets/' + id + '/image?thumb=' + thumb,
  workImage: (pack: number, asset: number) => base + '/works/' + pack + '/assets/' + asset + '/image',
  reviewImage: (pack: number, version: number, asset: number, thumb = true) =>
    moderation + '/packs/' + pack + '/versions/' + version + '/assets/' + asset + '?thumb=' + thumb,
  evidence: (id: number) => moderation + '/reports/' + id + '/image',
  chatImage: (conversation: number, message: number, ordinal = 0) => base + '/messages/' + conversation + '/' + message + '/asset?ordinal=' + ordinal,
  async blob(path: string, signal?: AbortSignal) {
    const response = await request.get(path, { ...config(), signal, responseType: 'blob' })
    return response as unknown as Blob
  }
}

export function stickerError(error: unknown) {
  const value = error as { msg?: string; response?: { data?: { msg?: string } } }
  return value?.msg || value?.response?.data?.msg || '暂时无法完成操作，请稍后重试'
}

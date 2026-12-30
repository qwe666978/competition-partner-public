import { ApiError, http } from '../../../api/http'
import { validId, validVersion, ordered, type GameItem, type Game } from '../personal-game/model'

export const modes = { UNKNOWN: '未填写', NONE: '该平台暂无愿意参与的区服', SELECTED: '指定区服' }
export type Choice = { mode: keyof typeof modes; regionIds: string[] }
export type Preference = {
  version: number
  mode: Choice['mode']
  platform: Parent
  platformSelected: boolean
  regions: GameItem[]
}
export type Page<T> = { items: T[]; page: number; size: number; total: number }
const exact = (v: object, keys: string) => Object.keys(v).sort().join(',') === keys
const invalid = () =>
  new ApiError(502, {
    code: 'GAME_REGION_SETTINGS_CONTRACT_INVALID',
    message: '区服设置响应无法核对，请重新读取服务器状态；不要重复保存。',
  })
export function validChoice(c: Choice) {
  return (
    Object.hasOwn(modes, c.mode) &&
    Array.isArray(c.regionIds) &&
    c.regionIds.every(validId) &&
    new Set(c.regionIds).size === c.regionIds.length &&
    (c.mode === 'SELECTED'
      ? c.regionIds.length >= 1 && c.regionIds.length <= 5
      : c.regionIds.length === 0)
  )
}
function item(v: unknown, state = true): v is GameItem {
  if (!v || typeof v !== 'object') return false
  const s = v as GameItem
  return (
    exact(s, state ? 'code,enabled,id,name' : 'code,id,name') &&
    validId(s.id) &&
    typeof s.code === 'string' &&
    /^[A-Z][A-Z0-9_]{1,39}$/.test(s.code) &&
    typeof s.name === 'string' &&
    !!s.name.trim() &&
    s.name.length <= 60 &&
    (!state || typeof s.enabled === 'boolean')
  )
}
function parentItem(v: unknown): v is Parent {
  if (!v || typeof v !== 'object') return false
  const p = v as Parent
  return (
    exact(p, 'code,enabled,gameId,id,name') &&
    validId(p.gameId) &&
    item({ id: p.id, code: p.code, name: p.name, enabled: p.enabled })
  )
}
function preference(v: unknown): Preference {
  if (!v || typeof v !== 'object') throw invalid()
  const p = v as Preference
  if (
    !exact(p, 'mode,platform,platformSelected,regions,version') ||
    !validVersion(p.version) ||
    !parentItem(p.platform) ||
    typeof p.platformSelected !== 'boolean' ||
    !Array.isArray(p.regions) ||
    !p.regions.every((s) => item(s)) ||
    !validChoice({ mode: p.mode, regionIds: p.regions.map((s) => s.id) }) ||
    (p.version === 0 && (p.mode !== 'UNKNOWN' || !p.platformSelected))
  )
    throw invalid()
  return structuredClone(p)
}
function page<T>(v: unknown, n: number, parse: (v: unknown) => T): Page<T> {
  if (!v || typeof v !== 'object') throw invalid()
  const p = v as Page<unknown>
  if (
    !exact(p, 'items,page,size,total') ||
    p.page !== n ||
    p.size !== 20 ||
    !validVersion(p.total) ||
    !Array.isArray(p.items) ||
    p.items.length > 20 ||
    p.items.length > Math.max(0, p.total - (n - 1) * 20)
  )
    throw invalid()
  return { ...p, items: p.items.map(parse) }
}
function id(platformId: string) {
  if (!validId(platformId)) throw new Error('请从已读取的平台清单选择。')
}
function pageNumber(n: number) {
  if (!Number.isSafeInteger(n) || n < 1 || n > 2147483647) throw new Error('页码不正确。')
}
export const toChoice = (p: Preference): Choice => ({
  mode: p.mode,
  regionIds: p.regions.map((s) => s.id),
})
export const sameChoice = (a: Choice, b: Choice) =>
  a.mode === b.mode && ordered(a.regionIds).join(',') === ordered(b.regionIds).join(',')
export type Parent = GameItem & { gameId: string }
const root = '/me/game-region-preferences'
export const regionSettingsApi = {
  async list(n: number) {
    pageNumber(n)
    const p = page((await http.get(root, { params: { page: n } })).data.data, n, preference)
    if (new Set(p.items.map((i) => i.platform.id)).size !== p.items.length) throw invalid()
    return p
  },
  async read(platformId: string) {
    id(platformId)
    const p = preference((await http.get(`${root}/${platformId}`)).data.data)
    if (p.platform.id !== platformId) throw invalid()
    return p
  },
  async save(platformId: string, version: number, choice: Choice) {
    id(platformId)
    if (!validVersion(version) || version >= Number.MAX_SAFE_INTEGER || !validChoice(choice))
      throw new Error('请核对版本，并选择1～5个区服或明确未填写/该游戏暂无愿意使用的平台。')
    const body = {
      expectedVersion: version,
      mode: choice.mode,
      regionIds: ordered(choice.regionIds),
    }
    const p = preference((await http.put(`${root}/${platformId}`, body)).data.data)
    if (
      p.platform.id !== platformId ||
      p.version !== version + 1 ||
      !sameChoice(toChoice(p), choice)
    )
      throw invalid()
    return p
  },
  async catalog(parent: Parent, n: number, keyword: string): Promise<Page<Game>> {
    if (!parentItem(parent) || !parent.enabled) throw new Error('请从已读取且启用的平台选择区服。')
    pageNumber(n)
    if (keyword.length > 60) throw new Error('搜索最多60字。')
    const p = page(
      (
        await http.get(`/matching-games/${parent.gameId}/platforms/${parent.id}/regions`, {
          params: { page: n, size: 20, keyword },
        })
      ).data.data,
      n,
      (v) => {
        if (!item(v, false)) throw invalid()
        return { id: v.id, code: v.code, name: v.name }
      },
    )
    if (new Set(p.items.map((i) => i.id)).size !== p.items.length) throw invalid()
    return p
  },
}

import { ApiError, http } from '../../../api/http'
import { validId, validVersion, ordered, type GameItem, type Game } from '../personal-game/model'

export const modes = { UNKNOWN: '未填写', NONE: '该游戏暂无愿意使用的平台', SELECTED: '指定平台' }
export type Choice = { mode: keyof typeof modes; platformIds: string[] }
export type Preference = {
  version: number
  mode: Choice['mode']
  game: GameItem
  gameSelected: boolean
  platforms: GameItem[]
}
export type Page<T> = { items: T[]; page: number; size: number; total: number }
const exact = (v: object, keys: string) => Object.keys(v).sort().join(',') === keys
const invalid = () =>
  new ApiError(502, {
    code: 'GAME_PLATFORM_SETTINGS_CONTRACT_INVALID',
    message: '平台设置响应无法核对，请重新读取服务器状态；不要重复保存。',
  })
export function validChoice(c: Choice) {
  return (
    Object.hasOwn(modes, c.mode) &&
    Array.isArray(c.platformIds) &&
    c.platformIds.every(validId) &&
    new Set(c.platformIds).size === c.platformIds.length &&
    (c.mode === 'SELECTED'
      ? c.platformIds.length >= 1 && c.platformIds.length <= 5
      : c.platformIds.length === 0)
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
function preference(v: unknown): Preference {
  if (!v || typeof v !== 'object') throw invalid()
  const p = v as Preference
  if (
    !exact(p, 'game,gameSelected,mode,platforms,version') ||
    !validVersion(p.version) ||
    !item(p.game) ||
    typeof p.gameSelected !== 'boolean' ||
    !Array.isArray(p.platforms) ||
    !p.platforms.every((s) => item(s)) ||
    !validChoice({ mode: p.mode, platformIds: p.platforms.map((s) => s.id) }) ||
    (p.version === 0 && p.mode !== 'UNKNOWN')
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
function id(game: string) {
  if (!validId(game)) throw new Error('请从已读取的游戏清单选择。')
}
function pageNumber(n: number) {
  if (!Number.isSafeInteger(n) || n < 1 || n > 2147483647) throw new Error('页码不正确。')
}
export const toChoice = (p: Preference): Choice => ({
  mode: p.mode,
  platformIds: p.platforms.map((s) => s.id),
})
export const sameChoice = (a: Choice, b: Choice) =>
  a.mode === b.mode && ordered(a.platformIds).join(',') === ordered(b.platformIds).join(',')
const root = '/me/game-platform-preferences'
export const platformSettingsApi = {
  async list(n: number) {
    pageNumber(n)
    const p = page((await http.get(root, { params: { page: n } })).data.data, n, preference)
    if (new Set(p.items.map((i) => i.game.id)).size !== p.items.length) throw invalid()
    return p
  },
  async read(game: string) {
    id(game)
    const p = preference((await http.get(`${root}/${game}`)).data.data)
    if (p.game.id !== game) throw invalid()
    return p
  },
  async save(game: string, version: number, choice: Choice) {
    id(game)
    if (!validVersion(version) || version >= Number.MAX_SAFE_INTEGER || !validChoice(choice))
      throw new Error('请核对版本，并选择1～5个平台或明确未填写/该游戏暂无愿意使用的平台。')
    const body = {
      expectedVersion: version,
      mode: choice.mode,
      platformIds: ordered(choice.platformIds),
    }
    const p = preference((await http.put(`${root}/${game}`, body)).data.data)
    if (p.game.id !== game || p.version !== version + 1 || !sameChoice(toChoice(p), choice))
      throw invalid()
    return p
  },
  async catalog(game: string, n: number, keyword: string): Promise<Page<Game>> {
    id(game)
    pageNumber(n)
    if (keyword.length > 60) throw new Error('搜索最多60字。')
    const p = page(
      (
        await http.get(`/matching-games/${game}/platforms`, {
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

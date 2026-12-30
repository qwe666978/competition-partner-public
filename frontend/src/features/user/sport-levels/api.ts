import { ApiError, http } from '../../../api/http'
import { validId, validVersion, type SportItem } from '../personal-sport/model'

export const modes = { UNKNOWN: '未填写', SELECTED: '已选择等级' }
export type Level = { index: number; code: string; name: string }
export type Choice = { mode: keyof typeof modes; scaleId: string | null; levelIndex: number | null }
export type Selection = {
  scaleId: string
  scaleCode: string
  scaleName: string
  scaleEnabled: boolean
  level: Level
}
export type Preference = {
  version: number
  mode: Choice['mode']
  sport: SportItem
  sportSelected: boolean
  selection: Selection | null
}
export type Page = { items: Preference[]; page: number; size: number; total: number }
export type Available = {
  sportId: string
  scale: { id: string; code: string; name: string; levels: Level[] } | null
}
const exact = (v: object, keys: string) => Object.keys(v).sort().join(',') === keys
const code = (v: unknown): v is string => typeof v === 'string' && /^[A-Z][A-Z0-9_]{1,39}$/.test(v)
const name = (v: unknown): v is string =>
  typeof v === 'string' &&
  !!v.trim() &&
  v === v.trim() &&
  v.length <= 60 &&
  !/[\p{Cc}\p{Cf}]/u.test(v)
const index = (v: unknown): v is number =>
  Number.isInteger(v) && (v as number) >= 0 && (v as number) <= 19
const invalid = () =>
  new ApiError(502, {
    code: 'PERSONAL_SPORT_LEVEL_CONTRACT_INVALID',
    message: '私人水平响应无法核对，请重新读取；不要重复保存。',
  })
function level(v: unknown): v is Level {
  if (!v || typeof v !== 'object') return false
  const l = v as Level
  return exact(l, 'code,index,name') && index(l.index) && code(l.code) && name(l.name)
}
export function validChoice(c: Choice): boolean {
  return c.mode === 'UNKNOWN'
    ? c.scaleId === null && c.levelIndex === null
    : c.mode === 'SELECTED' && validId(c.scaleId) && index(c.levelIndex)
}
export const toChoice = (p: Preference): Choice => ({
  mode: p.mode,
  scaleId: p.selection?.scaleId ?? null,
  levelIndex: p.selection?.level.index ?? null,
})
export const sameChoice = (a: Choice, b: Choice) =>
  a.mode === b.mode && a.scaleId === b.scaleId && a.levelIndex === b.levelIndex
function preference(v: unknown): Preference {
  if (!v || typeof v !== 'object') throw invalid()
  const p = v as Preference,
    s = p.sport
  if (
    !exact(p, 'mode,selection,sport,sportSelected,version') ||
    !validVersion(p.version) ||
    !s ||
    !exact(s, 'code,enabled,id,name') ||
    !validId(s.id) ||
    !code(s.code) ||
    !name(s.name) ||
    typeof s.enabled !== 'boolean' ||
    typeof p.sportSelected !== 'boolean'
  )
    throw invalid()
  if (p.mode === 'UNKNOWN') {
    if (p.selection !== null) throw invalid()
  } else if (p.mode === 'SELECTED') {
    const selected = p.selection
    if (
      p.version === 0 ||
      !selected ||
      !exact(selected, 'level,scaleCode,scaleEnabled,scaleId,scaleName') ||
      !validId(selected.scaleId) ||
      !code(selected.scaleCode) ||
      !name(selected.scaleName) ||
      typeof selected.scaleEnabled !== 'boolean' ||
      !level(selected.level)
    )
      throw invalid()
  } else throw invalid()
  return structuredClone(p)
}
const root = '/me/sport-level-preferences'
function path(sport: string) {
  if (!validId(sport)) throw new Error('请从已读取的本人项目清单选择。')
  return `${root}/${sport}`
}
export const levelSettingsApi = {
  async list(n: number): Promise<Page> {
    if (!Number.isSafeInteger(n) || n < 1 || n > 2147483647) throw new Error('项目页码不正确。')
    const p: Page = (await http.get(root, { params: { page: n } })).data.data
    if (
      !p ||
      !exact(p, 'items,page,size,total') ||
      p.page !== n ||
      p.size !== 20 ||
      !validVersion(p.total) ||
      !Array.isArray(p.items) ||
      p.items.length !== Math.min(20, Math.max(0, p.total - (n - 1) * 20))
    )
      throw invalid()
    const items = p.items.map(preference)
    if (new Set(items.map((i) => i.sport.id)).size !== items.length) throw invalid()
    return { ...p, items }
  },
  async read(sport: string): Promise<Preference> {
    const p = preference((await http.get(path(sport))).data.data)
    if (p.sport.id !== sport) throw invalid()
    return p
  },
  async available(sport: string): Promise<Available> {
    const p: Available = (await http.get(`${path(sport)}/available-scale`)).data.data
    if (!p || !exact(p, 'scale,sportId') || p.sportId !== sport) throw invalid()
    if (p.scale !== null) {
      const s = p.scale
      if (
        !s ||
        !exact(s, 'code,id,levels,name') ||
        !validId(s.id) ||
        !code(s.code) ||
        !name(s.name) ||
        !Array.isArray(s.levels) ||
        s.levels.length < 2 ||
        s.levels.length > 20 ||
        !s.levels.every((l, i) => level(l) && l.index === i) ||
        new Set(s.levels.map((l) => l.code)).size !== s.levels.length
      )
        throw invalid()
    }
    return structuredClone(p)
  },
  async save(sport: string, version: number, c: Choice): Promise<Preference> {
    const url = path(sport)
    if (!validVersion(version) || version >= Number.MAX_SAFE_INTEGER || !validChoice(c))
      throw new Error('请核对版本、量表与等级；未填写不等于第一个等级。')
    const p = preference(
      (
        await http.put(url, {
          expectedVersion: version,
          mode: c.mode,
          scaleId: c.scaleId,
          levelIndex: c.levelIndex,
          confirmed: true,
        })
      ).data.data,
    )
    if (
      p.sport.id !== sport ||
      p.version !== version + 1 ||
      !sameChoice(toChoice(p), c) ||
      (c.mode === 'SELECTED' &&
        (!p.sport.enabled || !p.sportSelected || !p.selection?.scaleEnabled))
    )
      throw invalid()
    return p
  },
}

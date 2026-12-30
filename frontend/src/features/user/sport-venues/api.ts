import { ApiError, http } from '../../../api/http'
import { validId, validVersion, ordered, type SportItem, type Sport } from '../personal-sport/model'

export const modes = { UNKNOWN: '未填写', NONE: '该城市暂无可达场地', SELECTED: '指定场地' }
export type Choice = { mode: keyof typeof modes; venueIds: string[] }
export type Preference = {
  version: number
  mode: Choice['mode']
  city: City
  venues: SportItem[]
}
export type City = { id: string; regionName: string; cityName: string; enabled: boolean }
function city(v: unknown, state = false): v is City {
  if (!v || typeof v !== 'object') return false
  const c = v as City
  return (
    exact(c, state ? 'cityName,enabled,id,regionName' : 'cityName,id,regionName') &&
    validId(c.id) &&
    typeof c.regionName === 'string' &&
    !!c.regionName.trim() &&
    c.regionName.length <= 60 &&
    typeof c.cityName === 'string' &&
    !!c.cityName.trim() &&
    c.cityName.length <= 60 &&
    (!state || typeof c.enabled === 'boolean')
  )
}
export type Page<T> = { items: T[]; page: number; size: number; total: number }
const exact = (v: object, keys: string) => Object.keys(v).sort().join(',') === keys
const invalid = () =>
  new ApiError(502, {
    code: 'SPORT_VENUE_SETTINGS_CONTRACT_INVALID',
    message: '场地设置响应无法核对，请重新读取服务器状态；不要重复保存。',
  })
export function validChoice(c: Choice) {
  return (
    Object.hasOwn(modes, c.mode) &&
    Array.isArray(c.venueIds) &&
    c.venueIds.every(validId) &&
    new Set(c.venueIds).size === c.venueIds.length &&
    (c.mode === 'SELECTED'
      ? c.venueIds.length >= 1 && c.venueIds.length <= 5
      : c.venueIds.length === 0)
  )
}
function item(v: unknown, state = true): v is SportItem {
  if (!v || typeof v !== 'object') return false
  const s = v as SportItem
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
    !exact(p, 'city,mode,venues,version') ||
    !validVersion(p.version) ||
    !city(p.city, true) ||
    !Array.isArray(p.venues) ||
    !p.venues.every((s) => item(s)) ||
    !validChoice({ mode: p.mode, venueIds: p.venues.map((s) => s.id) }) ||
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
function id(city: string) {
  if (!validId(city)) throw new Error('请从已读取的城市清单选择。')
}
function pageNumber(n: number) {
  if (!Number.isSafeInteger(n) || n < 1 || n > 2147483647) throw new Error('页码不正确。')
}
export const toChoice = (p: Preference): Choice => ({
  mode: p.mode,
  venueIds: p.venues.map((s) => s.id),
})
export const sameChoice = (a: Choice, b: Choice) =>
  a.mode === b.mode && ordered(a.venueIds).join(',') === ordered(b.venueIds).join(',')
const root = '/me/sport-venue-preferences'
export const venueSettingsApi = {
  async cities(n: number, keyword: string): Promise<Page<Omit<City, 'enabled'>>> {
    pageNumber(n)
    if (keyword.length > 60) throw new Error('搜索最多60字。')
    const p = page(
      (await http.get('/matching-cities', { params: { page: n, size: 20, keyword } })).data.data,
      n,
      (v) => {
        if (!city(v)) throw invalid()
        return v
      },
    )
    if (new Set(p.items.map((c) => c.id)).size !== p.items.length) throw invalid()
    return p
  },
  async list(n: number) {
    pageNumber(n)
    const p = page((await http.get(root, { params: { page: n } })).data.data, n, preference)
    if (
      p.items.some((i) => i.version < 1) ||
      new Set(p.items.map((i) => i.city.id)).size !== p.items.length
    )
      throw invalid()
    return p
  },
  async read(city: string) {
    id(city)
    const p = preference((await http.get(`${root}/${city}`)).data.data)
    if (p.city.id !== city) throw invalid()
    return p
  },
  async save(city: string, version: number, choice: Choice) {
    id(city)
    if (!validVersion(version) || version >= Number.MAX_SAFE_INTEGER || !validChoice(choice))
      throw new Error('请核对版本，并选择1～5个场地或明确未填写/该城市暂无可达场地。')
    const body = {
      expectedVersion: version,
      mode: choice.mode,
      venueIds: ordered(choice.venueIds),
    }
    const p = preference((await http.put(`${root}/${city}`, body)).data.data)
    if (p.city.id !== city || p.version !== version + 1 || !sameChoice(toChoice(p), choice))
      throw invalid()
    return p
  },
  async catalog(city: string, n: number, keyword: string): Promise<Page<Sport>> {
    id(city)
    pageNumber(n)
    if (keyword.length > 60) throw new Error('搜索最多60字。')
    const p = page(
      (
        await http.get(`/matching-cities/${city}/venues`, {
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

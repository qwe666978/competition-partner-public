import { ApiError, http } from '../../../api/http'
import { validId, validVersion } from '../../user/personal-sport/model'

export type AdminVenue = {
  id: string
  cityId: string
  code: string
  name: string
  enabled: boolean
  version: number
}
export type VenuePage = { items: AdminVenue[]; page: number; size: number; total: number }
export type VenueCommand =
  | { kind: 'create'; code: string; name: string; reason: string }
  | { kind: 'name'; venue: AdminVenue; name: string; reason: string }
  | { kind: 'state'; venue: AdminVenue; enabled: boolean; reason: string }
const codePattern = /^[A-Z][A-Z0-9_]{1,39}$/
export const validName = (v: string) =>
  !!v.trim() && v.trim().length <= 60 && !/[\p{Cc}\p{Cf}]/u.test(v.trim())
const exact = (v: object, keys: string) => Object.keys(v).sort().join(',') === keys
const invalid = () =>
  new ApiError(502, {
    code: 'SPORT_VENUE_CONTRACT_INVALID',
    message: '词典响应无法核对，请重新读取；不要重复提交写入。',
  })
function venue(v: unknown, parent: string): AdminVenue {
  if (!v || typeof v !== 'object') throw invalid()
  const s = v as AdminVenue
  if (
    !exact(s, 'cityId,code,enabled,id,name,version') ||
    !validId(s.id) ||
    s.cityId !== parent ||
    typeof s.code !== 'string' ||
    !codePattern.test(s.code) ||
    typeof s.name !== 'string' ||
    !validName(s.name) ||
    typeof s.enabled !== 'boolean' ||
    !validVersion(s.version) ||
    s.version < 1
  )
    throw invalid()
  return { ...s }
}
export function validCommand(c: VenueCommand) {
  if (!c.reason.trim() || c.reason.length > 400) return false
  if (c.kind === 'create') return codePattern.test(c.code) && validName(c.name)
  if (
    !validVersion(c.venue.version) ||
    c.venue.version < 1 ||
    c.venue.version >= Number.MAX_SAFE_INTEGER ||
    !validId(c.venue.id)
  )
    return false
  return c.kind === 'name'
    ? validName(c.name) && c.name.trim() !== c.venue.name
    : typeof c.enabled === 'boolean' && c.enabled !== c.venue.enabled
}
export const venueCatalogApi = {
  async list(parent: string, page: number, keyword: string): Promise<VenuePage> {
    if (!validId(parent) || !Number.isSafeInteger(page) || page < 1 || keyword.length > 60)
      throw new Error('请核对分页与搜索条件。')
    const p: VenuePage = (
      await http.get(`/admin/matching-cities/${parent}/venues`, {
        params: { page, size: 20, keyword },
      })
    ).data.data
    if (
      !p ||
      !exact(p, 'items,page,size,total') ||
      p.page !== page ||
      p.size !== 20 ||
      !validVersion(p.total) ||
      !Array.isArray(p.items) ||
      p.items.length > 20
    )
      throw invalid()
    const items = p.items.map((v) => venue(v, parent))
    if (new Set(items.map((s) => s.id)).size !== items.length) throw invalid()
    return { ...p, items }
  },
  async write(parent: string, c: VenueCommand) {
    if (!validId(parent) || !validCommand(c) || (c.kind !== 'create' && c.venue.cityId !== parent))
      throw new Error('请核对编码、名称、版本和操作理由。')
    const expected = c.kind === 'create' ? null : c.venue
    const response =
      c.kind === 'create'
        ? await http.post(`/admin/matching-cities/${parent}/venues`, {
            code: c.code,
            name: c.name.trim(),
            reason: c.reason.trim(),
          })
        : await http.put(
            `/admin/matching-cities/${parent}/venues/${c.venue.id}/${c.kind}`,
            c.kind === 'name'
              ? {
                  expectedVersion: c.venue.version,
                  name: c.name.trim(),
                  reason: c.reason.trim(),
                }
              : {
                  expectedVersion: c.venue.version,
                  enabled: c.enabled,
                  reason: c.reason.trim(),
                },
          )
    const result = venue(response.data.data, parent)
    if (
      expected &&
      (result.id !== expected.id ||
        result.code !== expected.code ||
        result.version !== expected.version + 1)
    )
      throw invalid()
    if (
      c.kind === 'create' &&
      (result.code !== c.code ||
        result.name !== c.name.trim() ||
        result.enabled ||
        result.version !== 1)
    )
      throw invalid()
    if (c.kind === 'name' && (result.name !== c.name.trim() || result.enabled !== c.venue.enabled))
      throw invalid()
    if (c.kind === 'state' && (result.enabled !== c.enabled || result.name !== c.venue.name))
      throw invalid()
    return result
  },
}

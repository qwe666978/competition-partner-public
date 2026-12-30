import { ApiError, http } from '../../../api/http'
import { validId, validVersion } from '../../user/personal-sport/model'

export type AdminSport = {
  id: string
  code: string
  name: string
  enabled: boolean
  version: number
}
export type CatalogPage = { items: AdminSport[]; page: number; size: number; total: number }
export type CatalogCommand =
  | { kind: 'create'; code: string; name: string; reason: string }
  | { kind: 'name'; sport: AdminSport; name: string; reason: string }
  | { kind: 'state'; sport: AdminSport; enabled: boolean; reason: string }
const codePattern = /^[A-Z][A-Z0-9_]{1,39}$/
export const validName = (v: string) =>
  !!v.trim() && v.trim().length <= 60 && !/[\p{Cc}\p{Cf}]/u.test(v.trim())
const exact = (v: object, keys: string) => Object.keys(v).sort().join(',') === keys
const invalid = () =>
  new ApiError(502, {
    code: 'SPORT_CATALOG_CONTRACT_INVALID',
    message: '词典响应无法核对，请重新读取；不要重复提交写入。',
  })
function sport(v: unknown): AdminSport {
  if (!v || typeof v !== 'object') throw invalid()
  const s = v as AdminSport
  if (
    !exact(s, 'code,enabled,id,name,version') ||
    !validId(s.id) ||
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
export function validCommand(c: CatalogCommand) {
  if (!c.reason.trim() || c.reason.length > 400) return false
  if (c.kind === 'create') return codePattern.test(c.code) && validName(c.name)
  if (
    !validVersion(c.sport.version) ||
    c.sport.version < 1 ||
    c.sport.version >= Number.MAX_SAFE_INTEGER ||
    !validId(c.sport.id)
  )
    return false
  return c.kind === 'name'
    ? validName(c.name) && c.name.trim() !== c.sport.name
    : typeof c.enabled === 'boolean' && c.enabled !== c.sport.enabled
}
export const sportCatalogApi = {
  async list(page: number, keyword: string): Promise<CatalogPage> {
    if (!Number.isSafeInteger(page) || page < 1 || keyword.length > 60)
      throw new Error('请核对分页与搜索条件。')
    const p: CatalogPage = (
      await http.get('/admin/matching-sports', { params: { page, size: 20, keyword } })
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
    const items = p.items.map(sport)
    if (new Set(items.map((s) => s.id)).size !== items.length) throw invalid()
    return { ...p, items }
  },
  async write(c: CatalogCommand) {
    if (!validCommand(c)) throw new Error('请核对编码、名称、版本和操作理由。')
    const expected = c.kind === 'create' ? null : c.sport
    const response =
      c.kind === 'create'
        ? await http.post('/admin/matching-sports', {
            code: c.code,
            name: c.name.trim(),
            reason: c.reason.trim(),
          })
        : await http.put(
            `/admin/matching-sports/${c.sport.id}/${c.kind}`,
            c.kind === 'name'
              ? { expectedVersion: c.sport.version, name: c.name.trim(), reason: c.reason.trim() }
              : { expectedVersion: c.sport.version, enabled: c.enabled, reason: c.reason.trim() },
          )
    const result = sport(response.data.data)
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
    if (c.kind === 'name' && (result.name !== c.name.trim() || result.enabled !== c.sport.enabled))
      throw invalid()
    if (c.kind === 'state' && (result.enabled !== c.enabled || result.name !== c.sport.name))
      throw invalid()
    return result
  },
}

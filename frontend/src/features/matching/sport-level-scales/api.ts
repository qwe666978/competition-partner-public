import { ApiError, http } from '../../../api/http'
import { validId, validVersion } from '../../user/personal-sport/model'

export type LevelInput = { code: string; name: string }
export type ScaleSummary = {
  id: string
  sportId: string
  code: string
  name: string
  levelCount: number
  enabled: boolean
  version: number
}
export type ScaleDetail = ScaleSummary & { levels: (LevelInput & { index: number })[] }
export type ScalePage = { items: ScaleSummary[]; page: number; size: number; total: number }
export type ScaleCommand =
  | { kind: 'create'; code: string; name: string; levels: LevelInput[]; reason: string }
  | { kind: 'state'; scale: ScaleDetail; enabled: boolean; reason: string }
const exact = (v: object, keys: string) => Object.keys(v).sort().join(',') === keys
const codePattern = /^[A-Z][A-Z0-9_]{1,39}$/
const label = (v: unknown): v is string =>
  typeof v === 'string' && !!v.trim() && v.trim().length <= 60 && !/[\p{Cc}\p{Cf}]/u.test(v.trim())
const invalid = () =>
  new ApiError(502, {
    code: 'SPORT_SCALE_CONTRACT_INVALID',
    message: '量表响应无法核对，请重新读取；不要重复提交写入。',
  })
const path = (parent: string) => {
  if (!validId(parent)) throw new Error('请核对所属运动项目。')
  return `/admin/matching-sports/${parent}/level-scales`
}
function summary(value: unknown, parent: string, detail = false): ScaleSummary {
  if (!value || typeof value !== 'object') throw invalid()
  const s = value as ScaleSummary
  if (
    !exact(
      s,
      detail
        ? 'code,enabled,id,levelCount,levels,name,sportId,version'
        : 'code,enabled,id,levelCount,name,sportId,version',
    ) ||
    !validId(s.id) ||
    s.sportId !== parent ||
    typeof s.code !== 'string' ||
    !codePattern.test(s.code) ||
    !label(s.name) ||
    s.name !== s.name.trim() ||
    !Number.isInteger(s.levelCount) ||
    s.levelCount < 2 ||
    s.levelCount > 20 ||
    typeof s.enabled !== 'boolean' ||
    !validVersion(s.version) ||
    s.version < 1
  )
    throw invalid()
  return s
}
function detail(value: unknown, parent: string, id?: string): ScaleDetail {
  const s = summary(value, parent, true) as ScaleDetail
  if ((id && s.id !== id) || !Array.isArray(s.levels) || s.levels.length !== s.levelCount)
    throw invalid()
  const levels = s.levels.map((l, i) => {
    if (
      !l ||
      !exact(l, 'code,index,name') ||
      l.index !== i ||
      typeof l.code !== 'string' ||
      !codePattern.test(l.code) ||
      !label(l.name) ||
      l.name !== l.name.trim()
    )
      throw invalid()
    return { ...l }
  })
  if (new Set(levels.map((l) => l.code)).size !== levels.length) throw invalid()
  return { ...s, levels }
}
export function validCommand(c: ScaleCommand): boolean {
  if (!c.reason.trim() || c.reason.length > 400) return false
  if (c.kind === 'state')
    return (
      validId(c.scale.id) &&
      validVersion(c.scale.version) &&
      c.scale.version >= 1 &&
      c.scale.version < Number.MAX_SAFE_INTEGER &&
      typeof c.enabled === 'boolean' &&
      c.enabled !== c.scale.enabled
    )
  return (
    codePattern.test(c.code) &&
    label(c.name) &&
    c.levels.length >= 2 &&
    c.levels.length <= 20 &&
    c.levels.every((l) => codePattern.test(l.code) && label(l.name)) &&
    new Set(c.levels.map((l) => l.code)).size === c.levels.length
  )
}
export const scaleApi = {
  async list(parent: string, page: number, keyword: string): Promise<ScalePage> {
    if (!Number.isSafeInteger(page) || page < 1 || keyword.length > 60)
      throw new Error('请核对分页和搜索条件。')
    const p: ScalePage = (await http.get(path(parent), { params: { page, size: 20, keyword } }))
      .data.data
    if (
      !p ||
      !exact(p, 'items,page,size,total') ||
      p.page !== page ||
      p.size !== 20 ||
      !validVersion(p.total) ||
      !Array.isArray(p.items) ||
      p.items.length !== Math.min(20, Math.max(0, p.total - (page - 1) * 20))
    )
      throw invalid()
    const items = p.items.map((v) => ({ ...summary(v, parent) }))
    if (
      new Set(items.map((s) => s.id)).size !== items.length ||
      new Set(items.map((s) => s.code)).size !== items.length ||
      items.filter((s) => s.enabled).length > 1
    )
      throw invalid()
    return { ...p, items }
  },
  async detail(parent: string, id: string): Promise<ScaleDetail> {
    if (!validId(id)) throw new Error('请核对量表编号。')
    return detail((await http.get(`${path(parent)}/${id}`)).data.data, parent, id)
  },
  async write(parent: string, c: ScaleCommand): Promise<ScaleDetail> {
    const root = path(parent)
    if (!validCommand(c) || (c.kind === 'state' && c.scale.sportId !== parent))
      throw new Error('请核对量表、等级和操作理由。')
    const expectedLevels =
      c.kind === 'create'
        ? c.levels.map((l, index) => ({ code: l.code, name: l.name.trim(), index }))
        : c.scale.levels
    const response =
      c.kind === 'create'
        ? await http.post(root, {
            code: c.code,
            name: c.name.trim(),
            levels: expectedLevels.map((l) => ({ code: l.code, name: l.name })),
            reason: c.reason.trim(),
          })
        : await http.put(`${root}/${c.scale.id}/state`, {
            expectedVersion: c.scale.version,
            enabled: c.enabled,
            reason: c.reason.trim(),
          })
    const result = detail(response.data.data, parent, c.kind === 'state' ? c.scale.id : undefined)
    if (
      result.code !== (c.kind === 'create' ? c.code : c.scale.code) ||
      result.name !== (c.kind === 'create' ? c.name.trim() : c.scale.name) ||
      result.enabled !== (c.kind === 'create' ? false : c.enabled) ||
      result.version !== (c.kind === 'create' ? 1 : c.scale.version + 1) ||
      result.levels.length !== expectedLevels.length ||
      result.levels.some(
        (l, i) => l.code !== expectedLevels[i]!.code || l.name !== expectedLevels[i]!.name,
      )
    )
      throw invalid()
    return result
  },
}

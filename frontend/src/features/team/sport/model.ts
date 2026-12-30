import { validId } from '../../user/personal-sport/model'
export interface SportItem {
  id: string
  code: string
  name: string
  enabled: boolean
}
export interface SportRule {
  mode: 'UNKNOWN' | 'SELECTED'
  sport: SportItem | null
}
export interface SportUpdate {
  expectedVersion: number
  mode: 'UNKNOWN' | 'SELECTED'
  sportId: string | null
}
export function isSportRule(value: unknown): value is SportRule {
  if (!value || typeof value !== 'object' || Object.keys(value).sort().join(',') !== 'mode,sport')
    return false
  const r = value as SportRule
  if (r.mode === 'UNKNOWN') return r.sport === null
  const s = r.sport
  return (
    r.mode === 'SELECTED' &&
    !!s &&
    Object.keys(s).sort().join(',') === 'code,enabled,id,name' &&
    validId(s.id) &&
    typeof s.code === 'string' &&
    /^[A-Z][A-Z0-9_]{1,39}$/.test(s.code) &&
    typeof s.name === 'string' &&
    !!s.name.trim() &&
    s.name.length <= 60 &&
    typeof s.enabled === 'boolean'
  )
}
export function isSportSnapshot(value: unknown): value is SportRule {
  return isSportRule(value) && (value.mode === 'UNKNOWN' || value.sport?.enabled === true)
}
export function updateBody(
  version: number,
  mode: SportUpdate['mode'],
  sportId: string | null,
): SportUpdate {
  if (
    !Number.isSafeInteger(version) ||
    version < 1 ||
    version >= Number.MAX_SAFE_INTEGER ||
    (mode === 'UNKNOWN' ? sportId !== null : mode !== 'SELECTED' || !validId(sportId))
  )
    throw new Error('请核对团队版本及运动项目。')
  return { expectedVersion: version, mode, sportId }
}

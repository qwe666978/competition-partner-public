import { validId } from '../../user/personal-game/model'
export interface RegionItem {
  id: string
  platformId: string
  code: string
  name: string
  enabled: boolean
}
export interface RegionRule {
  mode: 'UNKNOWN' | 'SELECTED'
  region: RegionItem | null
}
export interface RegionUpdate {
  expectedVersion: number
  mode: 'UNKNOWN' | 'SELECTED'
  regionId: string | null
}
export function isRegionRule(value: unknown): value is RegionRule {
  if (!value || typeof value !== 'object' || Object.keys(value).sort().join(',') !== 'mode,region')
    return false
  const r = value as RegionRule
  if (r.mode === 'UNKNOWN') return r.region === null
  const s = r.region
  return (
    r.mode === 'SELECTED' &&
    !!s &&
    Object.keys(s).sort().join(',') === 'code,enabled,id,name,platformId' &&
    validId(s.id) &&
    validId(s.platformId) &&
    typeof s.code === 'string' &&
    /^[A-Z][A-Z0-9_]{1,39}$/.test(s.code) &&
    typeof s.name === 'string' &&
    !!s.name.trim() &&
    s.name.length <= 60 &&
    !/[\p{Cc}\p{Cf}]/u.test(s.name) &&
    typeof s.enabled === 'boolean'
  )
}
export function isRegionSnapshot(value: unknown): value is RegionRule {
  return isRegionRule(value) && (value.mode === 'UNKNOWN' || value.region?.enabled === true)
}
export function updateBody(
  version: number,
  mode: RegionUpdate['mode'],
  regionId: string | null,
): RegionUpdate {
  if (
    !Number.isSafeInteger(version) ||
    version < 1 ||
    version >= Number.MAX_SAFE_INTEGER ||
    (mode === 'UNKNOWN' ? regionId !== null : mode !== 'SELECTED' || !validId(regionId))
  )
    throw new Error('请核对团队版本及区服要求。')
  return { expectedVersion: version, mode, regionId }
}

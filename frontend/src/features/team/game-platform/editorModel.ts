import { validId } from '../../user/personal-game/model'
export interface PlatformItem {
  id: string
  gameId: string
  code: string
  name: string
  enabled: boolean
}
export interface PlatformRule {
  mode: 'UNKNOWN' | 'SELECTED'
  platform: PlatformItem | null
}
export interface PlatformUpdate {
  expectedVersion: number
  mode: 'UNKNOWN' | 'SELECTED'
  platformId: string | null
}
export function isPlatformRule(value: unknown): value is PlatformRule {
  if (
    !value ||
    typeof value !== 'object' ||
    Object.keys(value).sort().join(',') !== 'mode,platform'
  )
    return false
  const r = value as PlatformRule
  if (r.mode === 'UNKNOWN') return r.platform === null
  const s = r.platform
  return (
    r.mode === 'SELECTED' &&
    !!s &&
    Object.keys(s).sort().join(',') === 'code,enabled,gameId,id,name' &&
    validId(s.id) &&
    validId(s.gameId) &&
    typeof s.code === 'string' &&
    /^[A-Z][A-Z0-9_]{1,39}$/.test(s.code) &&
    typeof s.name === 'string' &&
    !!s.name.trim() &&
    s.name.length <= 60 &&
    !/[\p{Cc}\p{Cf}]/u.test(s.name) &&
    typeof s.enabled === 'boolean'
  )
}
export function isPlatformSnapshot(value: unknown): value is PlatformRule {
  return isPlatformRule(value) && (value.mode === 'UNKNOWN' || value.platform?.enabled === true)
}
export function updateBody(
  version: number,
  mode: PlatformUpdate['mode'],
  platformId: string | null,
): PlatformUpdate {
  if (
    !Number.isSafeInteger(version) ||
    version < 1 ||
    version >= Number.MAX_SAFE_INTEGER ||
    (mode === 'UNKNOWN' ? platformId !== null : mode !== 'SELECTED' || !validId(platformId))
  )
    throw new Error('请核对团队版本及平台要求。')
  return { expectedVersion: version, mode, platformId }
}

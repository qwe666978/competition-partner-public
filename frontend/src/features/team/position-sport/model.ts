import { isSportRule, type SportItem } from '../sport/model'
import { validId } from '../../user/personal-sport/model'
export const modes = { UNKNOWN: '未填写', ANY: '不限位置', SELECTED: '接受指定位置' }
export interface PositionSportRule {
  mode: keyof typeof modes
  hardRequired: boolean
  sport: SportItem | null
  positions: SportItem[]
}
export interface PositionSportUpdate {
  expectedVersion: number
  mode: PositionSportRule['mode']
  hardRequired: boolean
  sportPositionIds: string[]
}
export function isPositionSportRule(value: unknown): value is PositionSportRule {
  if (!value || typeof value !== 'object') return false
  const r = value as PositionSportRule
  if (
    Object.keys(r).sort().join(',') !== 'hardRequired,mode,positions,sport' ||
    !Object.hasOwn(modes, r.mode) ||
    typeof r.hardRequired !== 'boolean' ||
    !Array.isArray(r.positions)
  )
    return false
  if (r.mode === 'UNKNOWN') return !r.hardRequired && r.sport === null && !r.positions.length
  if (!isSportRule({ mode: 'SELECTED', sport: r.sport })) return false
  if (r.mode === 'ANY') return !r.hardRequired && !r.positions.length
  return (
    r.positions.length >= 1 &&
    r.positions.length <= 5 &&
    new Set(r.positions.map((p) => p?.id)).size === r.positions.length &&
    r.positions.every((p) => isSportRule({ mode: 'SELECTED', sport: p }))
  )
}
export function isPositionSportSnapshot(value: unknown): value is PositionSportRule {
  return (
    isPositionSportRule(value) &&
    (value.mode === 'UNKNOWN' ||
      (value.sport?.enabled === true && value.positions.every((p) => p.enabled)))
  )
}
export function updateBody(
  version: number,
  mode: PositionSportRule['mode'],
  hardRequired: boolean,
  ids: string[],
): PositionSportUpdate {
  if (
    !Number.isSafeInteger(version) ||
    version < 1 ||
    version >= Number.MAX_SAFE_INTEGER ||
    !Object.hasOwn(modes, mode) ||
    typeof hardRequired !== 'boolean' ||
    !Array.isArray(ids) ||
    !ids.every(validId) ||
    new Set(ids).size !== ids.length ||
    (mode === 'SELECTED' ? ids.length < 1 || ids.length > 5 : !!ids.length || hardRequired)
  )
    throw new Error('请核对团队版本及1～5个同项目位置。')
  return {
    expectedVersion: version,
    mode,
    hardRequired,
    sportPositionIds: [...ids].sort((a, b) => (BigInt(a) < BigInt(b) ? -1 : 1)),
  }
}

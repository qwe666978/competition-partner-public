import { validId } from '../../user/personal-game/model'
export interface GameItem {
  id: string
  code: string
  name: string
  enabled: boolean
}
export interface GameRule {
  mode: 'UNKNOWN' | 'SELECTED'
  game: GameItem | null
}
export interface GameUpdate {
  expectedVersion: number
  mode: 'UNKNOWN' | 'SELECTED'
  gameId: string | null
}
export function isGameRule(value: unknown): value is GameRule {
  if (!value || typeof value !== 'object' || Object.keys(value).sort().join(',') !== 'game,mode')
    return false
  const r = value as GameRule
  if (r.mode === 'UNKNOWN') return r.game === null
  const s = r.game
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
    !/[\p{Cc}\p{Cf}]/u.test(s.name) &&
    typeof s.enabled === 'boolean'
  )
}
export function isGameSnapshot(value: unknown): value is GameRule {
  return isGameRule(value) && (value.mode === 'UNKNOWN' || value.game?.enabled === true)
}
export function updateBody(
  version: number,
  mode: GameUpdate['mode'],
  gameId: string | null,
): GameUpdate {
  if (
    !Number.isSafeInteger(version) ||
    version < 1 ||
    version >= Number.MAX_SAFE_INTEGER ||
    (mode === 'UNKNOWN' ? gameId !== null : mode !== 'SELECTED' || !validId(gameId))
  )
    throw new Error('请核对团队版本及游戏要求。')
  return { expectedVersion: version, mode, gameId }
}

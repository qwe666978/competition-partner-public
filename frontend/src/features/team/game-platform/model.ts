import { validId } from '../../user/personal-game/model'
import { isGameSnapshot } from '../game/model'
export interface PlatformRule {
  mode: 'UNKNOWN' | 'SELECTED'
  platform: { id: string; gameId: string; code: string; name: string; enabled: boolean } | null
}
export function isPlatformSnapshot(value: unknown, game: unknown): value is PlatformRule {
  if (
    !value ||
    typeof value !== 'object' ||
    Object.keys(value).sort().join(',') !== 'mode,platform'
  )
    return false
  const r = value as PlatformRule
  if (r.mode === 'UNKNOWN') return r.platform === null
  const p = r.platform
  return (
    r.mode === 'SELECTED' &&
    !!p &&
    Object.keys(p).sort().join(',') === 'code,enabled,gameId,id,name' &&
    validId(p.id) &&
    validId(p.gameId) &&
    typeof p.code === 'string' &&
    /^[A-Z][A-Z0-9_]{1,39}$/.test(p.code) &&
    typeof p.name === 'string' &&
    !!p.name.trim() &&
    p.name.length <= 60 &&
    !/[\p{Cc}\p{Cf}]/u.test(p.name) &&
    p.enabled === true &&
    isGameSnapshot(game) &&
    game.mode === 'SELECTED' &&
    game.game?.id === p.gameId
  )
}

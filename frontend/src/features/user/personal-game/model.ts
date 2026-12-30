import { validId, ordered } from '../personal-sport/model'
export { validVersion, validId, ordered } from '../personal-sport/model'
export const modeLabels = { UNKNOWN: '未填写', NONE: '明确暂无意愿', SELECTED: '选择电竞游戏' }
export type GameMode = keyof typeof modeLabels
export interface Game {
  id: string
  code: string
  name: string
}
export interface GameItem extends Game {
  enabled: boolean
}
export interface Preference {
  version: number
  mode: GameMode
  games: GameItem[]
}
export interface Intent {
  mode: GameMode
  gameIds: string[]
}
export interface Catalog {
  items: Game[]
  page: number
  size: number
  total: number
}
export function validIntent(v: Intent): boolean {
  return (
    Object.hasOwn(modeLabels, v.mode) &&
    Array.isArray(v.gameIds) &&
    v.gameIds.every(validId) &&
    new Set(v.gameIds).size === v.gameIds.length &&
    (v.mode === 'SELECTED'
      ? v.gameIds.length >= 1 && v.gameIds.length <= 5
      : v.gameIds.length === 0)
  )
}
export const toIntent = (v: Preference): Intent => ({
  mode: v.mode,
  gameIds: v.games.map((s) => s.id),
})
export const sameIntent = (a: Intent, b: Intent) =>
  a.mode === b.mode && ordered(a.gameIds).join(',') === ordered(b.gameIds).join(',')

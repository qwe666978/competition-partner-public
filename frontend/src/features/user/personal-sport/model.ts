export const modeLabels = { UNKNOWN: '未填写', NONE: '明确暂无意愿', SELECTED: '选择运动项目' }
export type SportMode = keyof typeof modeLabels
export interface Sport {
  id: string
  code: string
  name: string
}
export interface SportItem extends Sport {
  enabled: boolean
}
export interface Preference {
  version: number
  mode: SportMode
  sports: SportItem[]
}
export interface Intent {
  mode: SportMode
  sportIds: string[]
}
export interface Consent {
  version: number
  useForMatching: boolean
}
export interface Catalog {
  items: Sport[]
  page: number
  size: number
  total: number
}
export const validVersion = (v: unknown): v is number =>
  Number.isSafeInteger(v) && (v as number) >= 0
export const validId = (v: unknown): v is string =>
  typeof v === 'string' && /^[1-9][0-9]{0,18}$/.test(v) && BigInt(v) <= 9223372036854775807n
export const ordered = (ids: string[]) =>
  [...ids].sort((a, b) => (BigInt(a) < BigInt(b) ? -1 : BigInt(a) > BigInt(b) ? 1 : 0))
export function validIntent(v: Intent): boolean {
  return (
    Object.hasOwn(modeLabels, v.mode) &&
    Array.isArray(v.sportIds) &&
    v.sportIds.every(validId) &&
    new Set(v.sportIds).size === v.sportIds.length &&
    (v.mode === 'SELECTED'
      ? v.sportIds.length >= 1 && v.sportIds.length <= 5
      : v.sportIds.length === 0)
  )
}
export const toIntent = (v: Preference): Intent => ({
  mode: v.mode,
  sportIds: v.sports.map((s) => s.id),
})
export const sameIntent = (a: Intent, b: Intent) =>
  a.mode === b.mode && ordered(a.sportIds).join(',') === ordered(b.sportIds).join(',')

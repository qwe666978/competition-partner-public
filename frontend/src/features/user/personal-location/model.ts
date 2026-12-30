import type { LocationCity } from '../../team/position-location/model'
export const modeLabels = { UNKNOWN: '未填写', ANY_CITY: '不限城市', SELECTED_CITIES: '限定城市' }
export type PersonalMode = keyof typeof modeLabels
export const modeHelp: Record<PersonalMode, string> = {
  UNKNOWN: '未填写不代表不限城市，不从旧城市文字推断。',
  ANY_CITY: '接受不同城市的合作，仍需核对其他条件，不表示可到达所有地点。',
  SELECTED_CITIES: '选择1～5个接受合作的城市，不是常住地、GPS或精确地址。',
}
export interface LocationChoice {
  mode: PersonalMode
  cityIds: string[]
  useForMatching: boolean
  displaySummary: boolean
}
export interface LocationPreference {
  version: number
  mode: PersonalMode
  cities: LocationCity[]
  unavailableCityIds: string[]
  useForMatching: boolean
  displaySummary: boolean
}
export interface LocationUpdate extends LocationChoice {
  expectedVersion: number
}
export const isMode = (v: unknown): v is PersonalMode =>
  typeof v === 'string' && Object.hasOwn(modeLabels, v)
export function isChoice(v: unknown): v is LocationChoice {
  if (!v || typeof v !== 'object') return false
  const c = v as LocationChoice
  return (
    isMode(c.mode) &&
    typeof c.useForMatching === 'boolean' &&
    typeof c.displaySummary === 'boolean' &&
    (!c.displaySummary || c.useForMatching) &&
    Array.isArray(c.cityIds) &&
    (c.mode !== 'SELECTED_CITIES' ||
      (c.cityIds.length >= 1 &&
        c.cityIds.length <= 5 &&
        new Set(c.cityIds).size === c.cityIds.length &&
        c.cityIds.every(
          (id) =>
            typeof id === 'string' &&
            /^[1-9][0-9]{0,18}$/.test(id) &&
            BigInt(id) <= 9223372036854775807n,
        )))
  )
}
const sort = (ids: string[]) => [...ids].sort((a, b) => (BigInt(a) < BigInt(b) ? -1 : 1))
export function toChoice(p: LocationPreference): LocationChoice {
  return {
    mode: p.mode,
    cityIds: p.cities.map((c) => c.id),
    useForMatching: p.useForMatching,
    displaySummary: p.displaySummary,
  }
}
export function updateBody(version: number, c: LocationChoice): LocationUpdate {
  if (
    !isChoice(c) ||
    !Number.isSafeInteger(version) ||
    version < 0 ||
    version >= Number.MAX_SAFE_INTEGER
  )
    throw new Error('请核对城市、授权与版本。')
  return {
    expectedVersion: version,
    mode: c.mode,
    cityIds: c.mode === 'SELECTED_CITIES' ? sort(c.cityIds) : [],
    useForMatching: c.useForMatching,
    displaySummary: c.displaySummary,
  }
}
export function canSubmit(p: LocationPreference, c: LocationChoice) {
  if (!isChoice(c)) return false
  if (c.mode !== 'SELECTED_CITIES' || !c.cityIds.some((id) => p.unavailableCityIds.includes(id)))
    return true
  return (
    c.mode === p.mode &&
    JSON.stringify(sort(c.cityIds)) === JSON.stringify(sort(p.cities.map((c) => c.id))) &&
    (!c.useForMatching || p.useForMatching) &&
    (!c.displaySummary || p.displaySummary) &&
    ((p.useForMatching && !c.useForMatching) || (p.displaySummary && !c.displaySummary))
  )
}

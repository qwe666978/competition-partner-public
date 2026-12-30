import { validId, ordered } from '../../user/personal-sport/model'
export type City = { id: string; regionName: string; cityName: string; enabled: boolean }
export type Venue = { id: string; code: string; name: string; enabled: boolean }
export type Choice = { mode: 'UNKNOWN' | 'SELECTED'; cityId: string | null; venueIds: string[] }
export type Update = Choice & { expectedVersion: number }
export type Rule = { mode: Choice['mode']; city: City | null; venues: Venue[] }
export const empty = (): Choice => ({ mode: 'UNKNOWN', cityId: null, venueIds: [] })
const exact = (value: object, keys: string) => Object.keys(value).sort().join(',') === keys
export function isCity(value: unknown): value is City {
  if (!value || typeof value !== 'object') return false
  const c = value as City
  return (
    exact(c, 'cityName,enabled,id,regionName') &&
    validId(c.id) &&
    typeof c.regionName === 'string' &&
    !!c.regionName.trim() &&
    c.regionName.length <= 60 &&
    typeof c.cityName === 'string' &&
    !!c.cityName.trim() &&
    c.cityName.length <= 60 &&
    typeof c.enabled === 'boolean'
  )
}
export function isVenue(value: unknown): value is Venue {
  if (!value || typeof value !== 'object') return false
  const v = value as Venue
  return (
    exact(v, 'code,enabled,id,name') &&
    validId(v.id) &&
    typeof v.code === 'string' &&
    /^[A-Z][A-Z0-9_]{1,39}$/.test(v.code) &&
    typeof v.name === 'string' &&
    !!v.name.trim() &&
    v.name.length <= 60 &&
    typeof v.enabled === 'boolean'
  )
}
export function validChoice(c: Choice) {
  return (
    !!c &&
    Array.isArray(c.venueIds) &&
    c.venueIds.every(validId) &&
    new Set(c.venueIds).size === c.venueIds.length &&
    (c.mode === 'UNKNOWN'
      ? c.cityId === null && !c.venueIds.length
      : c.mode === 'SELECTED' &&
        validId(c.cityId) &&
        c.venueIds.length >= 1 &&
        c.venueIds.length <= 5)
  )
}
export function isVenueRule(value: unknown): value is Rule {
  if (!value || typeof value !== 'object' || !exact(value, 'city,mode,venues')) return false
  const r = value as Rule
  return (
    Array.isArray(r.venues) &&
    r.venues.every(isVenue) &&
    (r.mode === 'UNKNOWN' ? r.city === null : isCity(r.city)) &&
    validChoice({ mode: r.mode, cityId: r.city?.id ?? null, venueIds: r.venues.map((v) => v.id) })
  )
}
export const isVenueSnapshot = (value: unknown): value is Rule =>
  isVenueRule(value) &&
  (value.mode === 'UNKNOWN' || (!!value.city?.enabled && value.venues.every((v) => v.enabled)))
export const choiceOf = (r: Rule): Choice => ({
  mode: r.mode,
  cityId: r.city?.id ?? null,
  venueIds: r.venues.map((v) => v.id),
})
export const same = (a: Choice, b: Choice) =>
  a.mode === b.mode &&
  a.cityId === b.cityId &&
  ordered(a.venueIds).join(',') === ordered(b.venueIds).join(',')
export function updateBody(version: number, choice: Choice): Update {
  if (
    !Number.isSafeInteger(version) ||
    version < 1 ||
    version >= Number.MAX_SAFE_INTEGER ||
    !validChoice(choice)
  )
    throw new Error('请核对团队版本、城市和1～5个场地。')
  return {
    expectedVersion: version,
    mode: choice.mode,
    cityId: choice.cityId,
    venueIds: ordered(choice.venueIds),
  }
}

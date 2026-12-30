export interface LocationCity {
  id: string
  regionName: string
  cityName: string
}
export interface LocationRequirement {
  mode: 'UNKNOWN' | 'ANY_CITY' | 'SELECTED_CITIES'
  cities: LocationCity[]
}
export const locationLabels = {
  UNKNOWN: '未填写',
  ANY_CITY: '不限城市',
  SELECTED_CITIES: '限定城市',
}
export const locationHelp = {
  UNKNOWN: '未填写不代表不限城市，不从旧城市文字推断。',
  ANY_CITY: '明确不限定城市，其他合作条件仍须核对。',
  SELECTED_CITIES: '选择1～5个启用城市，只判断集合，不判断距离、场地或交通可达性。',
}
export interface PositionLocationItem {
  positionId: string
  positionCode: string
  title: string
  locationRequirement: LocationRequirement
  unavailableCityIds: string[]
}
export interface PositionLocationForm {
  positionId: string
  positionCode: string
  title: string
  mode: LocationRequirement['mode']
  cityIds: string[]
  knownCities: LocationCity[]
  unavailableCityIds: string[]
}
export interface PositionLocationUpdate {
  expectedVersion: number
  positions: { positionCode: string; mode: LocationRequirement['mode']; cityIds: string[] }[]
}
export function toForm(items: PositionLocationItem[]): PositionLocationForm[] {
  return items.map((p) => ({
    positionId: p.positionId,
    positionCode: p.positionCode,
    title: p.title,
    mode: p.locationRequirement.mode,
    cityIds: p.locationRequirement.cities.map((c) => c.id),
    knownCities: p.locationRequirement.cities.map((c) => ({ ...c })),
    unavailableCityIds: [...p.unavailableCityIds],
  }))
}
export function validateForm(rows: PositionLocationForm[]): string[] {
  if (
    !rows.length ||
    rows.length > 20 ||
    new Set(rows.map((r) => r.positionCode)).size !== rows.length
  )
    return ['请重新读取完整岗位清单。']
  return rows.flatMap((r) => {
    if (!Object.hasOwn(locationLabels, r.mode)) return [`${r.title}：地点状态无效。`]
    if (r.mode !== 'SELECTED_CITIES') return []
    if (
      r.cityIds.length < 1 ||
      r.cityIds.length > 5 ||
      new Set(r.cityIds).size !== r.cityIds.length ||
      r.cityIds.some((id) => !/^[1-9][0-9]{0,18}$/.test(id) || BigInt(id) > 9223372036854775807n)
    )
      return [`${r.title}：请选择1～5个不同城市。`]
    return r.cityIds.some((id) => r.unavailableCityIds.includes(id))
      ? [`${r.title}：请移除已停用城市后重新选择。`]
      : []
  })
}
export function updateBody(
  expectedVersion: number,
  rows: PositionLocationForm[],
): PositionLocationUpdate {
  if (validateForm(rows).length || !Number.isSafeInteger(expectedVersion) || expectedVersion < 1)
    throw new Error('请核对地点条件和版本。')
  return {
    expectedVersion,
    positions: rows
      .map((r) => ({
        positionCode: r.positionCode,
        mode: r.mode,
        cityIds:
          r.mode === 'SELECTED_CITIES'
            ? [...r.cityIds].sort((a, b) => (BigInt(a) < BigInt(b) ? -1 : 1))
            : [],
      }))
      .sort((a, b) => (a.positionCode < b.positionCode ? -1 : 1)),
  }
}
export function copyUpdate(body: PositionLocationUpdate): PositionLocationUpdate {
  return {
    expectedVersion: body.expectedVersion,
    positions: body.positions.map((p) => ({ ...p, cityIds: [...p.cityIds] })),
  }
}
function exact(value: Record<string, unknown>, keys: string[]) {
  return Object.keys(value).length === keys.length && keys.every((key) => Object.hasOwn(value, key))
}
export function isLocationRequirement(value: unknown): value is LocationRequirement {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return false
  const r = value as Record<string, unknown>
  if (!exact(r, ['mode', 'cities']) || !Array.isArray(r.cities)) return false
  if (r.mode === 'UNKNOWN' || r.mode === 'ANY_CITY') return r.cities.length === 0
  if (r.mode !== 'SELECTED_CITIES' || r.cities.length < 1 || r.cities.length > 5) return false
  const ids = new Set<string>()
  return r.cities.every((city: unknown) => {
    if (!city || typeof city !== 'object' || Array.isArray(city)) return false
    const c = city as Record<string, unknown>
    if (
      !exact(c, ['id', 'regionName', 'cityName']) ||
      typeof c.id !== 'string' ||
      !/^[1-9][0-9]{0,18}$/.test(c.id)
    )
      return false
    if (BigInt(c.id) > 9223372036854775807n || ids.has(c.id)) return false
    ids.add(c.id)
    return [c.regionName, c.cityName].every(
      (name) => typeof name === 'string' && name.trim().length > 0 && name.length <= 60,
    )
  })
}
export function hasPositionLocation(value: unknown): boolean {
  return (
    Array.isArray(value) &&
    value.length > 0 &&
    value.length <= 20 &&
    value.every((p) => p && isLocationRequirement(p.locationRequirement))
  )
}

import { http, ApiError } from '../../../api/http'
import { isLocationRequirement } from '../../team/position-location/model'
import { updateBody, type LocationPreference, type LocationUpdate } from './model'
const path = '/me/location-preference'
const invalid = () =>
  new ApiError(502, {
    code: 'PERSONAL_LOCATION_CONTRACT_INVALID',
    message: '个人城市响应无法完整核对，请读取服务器状态。',
  })
function preference(value: unknown): LocationPreference {
  if (!value || typeof value !== 'object') throw invalid()
  const p = value as LocationPreference
  if (
    Object.keys(p).sort().join(',') !==
      'cities,displaySummary,mode,unavailableCityIds,useForMatching,version' ||
    !Number.isSafeInteger(p.version) ||
    p.version < 0 ||
    !isLocationRequirement({ mode: p.mode, cities: p.cities }) ||
    typeof p.useForMatching !== 'boolean' ||
    typeof p.displaySummary !== 'boolean' ||
    (p.displaySummary && !p.useForMatching) ||
    !Array.isArray(p.unavailableCityIds) ||
    new Set(p.unavailableCityIds).size !== p.unavailableCityIds.length ||
    p.unavailableCityIds.some(
      (id) => typeof id !== 'string' || !p.cities.some((c) => c.id === id),
    ) ||
    (p.version === 0 && (p.mode !== 'UNKNOWN' || p.useForMatching || p.displaySummary))
  )
    throw invalid()
  return {
    ...p,
    cities: p.cities.map((c) => ({ ...c })),
    unavailableCityIds: [...p.unavailableCityIds],
  }
}
export const personalLocationApi = {
  async read() {
    return preference((await http.get(path)).data.data)
  },
  async save(body: LocationUpdate) {
    const request = updateBody(body.expectedVersion, body)
    const r = preference((await http.put(path, request)).data.data)
    if (
      r.version !== request.expectedVersion + 1 ||
      r.mode !== request.mode ||
      r.useForMatching !== request.useForMatching ||
      r.displaySummary !== request.displaySummary ||
      JSON.stringify(r.cities.map((c) => c.id).sort()) !==
        JSON.stringify([...request.cityIds].sort())
    )
      throw invalid()
    return r
  },
}

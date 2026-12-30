import { http, ApiError } from '../../../api/http'
import { isLocationRequirement, type LocationCity } from './model'
export async function cityPage(
  keyword: string,
  page: number,
): Promise<{ items: LocationCity[]; total: number }> {
  const r = (await http.get('/matching-cities', { params: { keyword, page, size: 20 } })).data.data
  if (
    !r ||
    r.page !== page ||
    r.size !== 20 ||
    !Number.isSafeInteger(r.total) ||
    r.total < 0 ||
    !Array.isArray(r.items) ||
    r.items.length > 20 ||
    new Set(r.items.map((c: LocationCity) => c.id)).size !== r.items.length ||
    r.items.some((c: unknown) => !isLocationRequirement({ mode: 'SELECTED_CITIES', cities: [c] }))
  )
    throw new ApiError(502, {
      code: 'CITY_CONTRACT_INVALID',
      message: '城市列表无法核对，请重试。',
    })
  return { items: r.items, total: r.total }
}

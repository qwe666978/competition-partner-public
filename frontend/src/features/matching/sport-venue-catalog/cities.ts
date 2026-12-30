import { ApiError, http } from '../../../api/http'
import { validId, validVersion } from '../../user/personal-sport/model'
import { validName } from './api'
export type AdminCity = {
  id: string
  regionName: string
  cityName: string
  enabled: boolean
  version: number
}
export type CityPage = { items: AdminCity[]; page: number; size: number; total: number }
const invalid = () =>
  new ApiError(502, {
    code: 'VENUE_CITY_CONTRACT_INVALID',
    message: '城市清单响应无法核对，请重新读取，不要手填编号。',
  })
export const venueCityApi = {
  async list(page: number, keyword: string): Promise<CityPage> {
    if (!Number.isSafeInteger(page) || page < 1 || keyword.length > 60)
      throw new Error('请核对城市搜索和分页。')
    const p: CityPage = (
      await http.get('/admin/matching-cities', { params: { page, size: 20, keyword } })
    ).data.data
    if (
      !p ||
      Object.keys(p).sort().join(',') !== 'items,page,size,total' ||
      p.page !== page ||
      p.size !== 20 ||
      !validVersion(p.total) ||
      !Array.isArray(p.items) ||
      p.items.length > 20
    )
      throw invalid()
    for (const c of p.items) {
      if (
        !c ||
        Object.keys(c).sort().join(',') !== 'cityName,enabled,id,regionName,version' ||
        !validId(c.id) ||
        !validVersion(c.version) ||
        c.version < 1 ||
        typeof c.enabled !== 'boolean' ||
        typeof c.regionName !== 'string' ||
        !validName(c.regionName) ||
        typeof c.cityName !== 'string' ||
        !validName(c.cityName)
      )
        throw invalid()
    }
    if (new Set(p.items.map((c) => c.id)).size !== p.items.length) throw invalid()
    return p
  },
}

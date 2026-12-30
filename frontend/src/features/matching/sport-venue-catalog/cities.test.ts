import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { venueCityApi as api } from './cities'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn() },
}))
const city = { id: '5', regionName: '合成区', cityName: '合成城', enabled: false, version: 1 }
const page = { items: [city], page: 1, size: 20, total: 1 }
beforeEach(() => vi.resetAllMocks())
it('按管理员接口读取停用城市，不采用公共清单', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: page } })
  expect(await api.list(1, '合成')).toEqual(page)
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/admin/matching-cities', {
    params: { page: 1, size: 20, keyword: '合成' },
  })
})
it.each([
  null,
  {},
  { ...page, page: 2 },
  { ...page, items: [city, city] },
  { ...page, items: [{ ...city, version: 0 }] },
  { ...page, items: [{ ...city, id: 5 }] },
  { ...page, items: [{ ...city, cityName: 'x\u200by' }] },
  { ...page, items: [{ ...city, enabled: 'false' }] },
  { ...page, items: [{ ...city, private: 'x' }] },
])('畸形城市清单拒绝%j', async (value) => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: value } })
  await expect(api.list(1, '')).rejects.toThrow()
})
it.each([0, -1, 1.5, Number.MAX_SAFE_INTEGER + 1])('不发送非法页码%s', async (p) => {
  await expect(api.list(p, '')).rejects.toThrow()
  expect(http.get).not.toHaveBeenCalled()
})

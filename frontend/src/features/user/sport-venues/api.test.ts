import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { venueSettingsApi as api, validChoice, type Preference } from './api'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
const city = { id: '1', regionName: '合成地区', cityName: '合成城市', enabled: true }
const pref = (v = 0): Preference => ({
  version: v,
  mode: 'UNKNOWN',
  city,
  venues: [],
})
const response = (data: unknown) => ({ data: { data } })
beforeEach(() => vi.resetAllMocks())
it('enabled city lookup uses only public city fields', async () => {
  vi.mocked(http.get).mockResolvedValue(
    response({
      page: 1,
      size: 20,
      total: 1,
      items: [{ id: '1', regionName: '合成地区', cityName: '合成城' }],
    }),
  )
  expect((await api.cities(1, '合成')).items).toHaveLength(1)
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/matching-cities', {
    params: { page: 1, size: 20, keyword: '合成' },
  })
})
it('public city lookup rejects hidden management fields', async () => {
  vi.mocked(http.get).mockResolvedValue(response({ page: 1, size: 20, total: 1, items: [city] }))
  await expect(api.cities(1, '')).rejects.toThrow('响应无法核对')
})
it('saved city list cannot contain never-saved version zero', async () => {
  vi.mocked(http.get).mockResolvedValue(response({ page: 1, size: 20, total: 1, items: [pref()] }))
  await expect(api.list(1)).rejects.toThrow('响应无法核对')
})
it('reads only the current session list and exact project ID', async () => {
  vi.mocked(http.get)
    .mockResolvedValueOnce(response({ page: 1, size: 20, total: 1, items: [pref(1)] }))
    .mockResolvedValueOnce(response(pref()))
  await api.list(1)
  await api.read('1')
  expect(http.get).toHaveBeenNthCalledWith(1, '/me/sport-venue-preferences', {
    params: { page: 1 },
  })
  expect(http.get).toHaveBeenNthCalledWith(2, '/me/sport-venue-preferences/1')
})
it('save contains no identity or consent and validates exact receipt', async () => {
  const venues = ['2', '10'].map((id) => ({ id, code: 'VENUE', name: '合成场地', enabled: true }))
  vi.mocked(http.put).mockResolvedValue(response({ ...pref(2), mode: 'SELECTED', venues }))
  await api.save('1', 1, { mode: 'SELECTED', venueIds: ['10', '2'] })
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/sport-venue-preferences/1', {
    expectedVersion: 1,
    mode: 'SELECTED',
    venueIds: ['2', '10'],
  })
})
it.each([
  { ...pref(), actor: '2' },
  { ...pref(), city: { ...city, id: 1 } },
  { ...pref(), city: { ...city, email: 'private' } },
  { ...pref(), mode: 'NONE' },
  { ...pref(1), mode: 'SELECTED', venues: [] },
  { ...pref(1), sportSelected: 'true' },
  {
    ...pref(1),
    mode: 'SELECTED',
    venues: [
      { id: '1', code: 'VENUE', name: '场地', enabled: true },
      { id: '1', code: 'VENUE', name: '场地', enabled: true },
    ],
  },
  { ...pref(1), mode: 'SELECTED', venues: [{ ...city, privateFile: 'secret' }] },
])('rejects extra private or inconsistent detail fields %#', async (p) => {
  vi.mocked(http.get).mockResolvedValue(response(p))
  await expect(api.read('1')).rejects.toThrow('响应无法核对')
})
it('rejects wrong project and mismatched successful writes', async () => {
  vi.mocked(http.get).mockResolvedValue(response({ ...pref(), city: { ...city, id: '2' } }))
  await expect(api.read('1')).rejects.toThrow('响应无法核对')
  vi.mocked(http.put).mockResolvedValue(response(pref(4)))
  await expect(api.save('1', 1, { mode: 'UNKNOWN', venueIds: [] })).rejects.toThrow('响应无法核对')
})
it.each([
  { mode: 'SELECTED', venueIds: [] },
  { mode: 'NONE', venueIds: ['1'] },
  { mode: 'SELECTED', venueIds: ['1', '1'] },
  { mode: 'SELECTED', venueIds: ['1', '2', '3', '4', '5', '6'] },
  { mode: 'SELECTED', venueIds: ['01'] },
])('does not send invalid choices %#', async (c) => {
  expect(validChoice(c as Parameters<typeof api.save>[2])).toBe(false)
  await expect(api.save('1', 1, c as Parameters<typeof api.save>[2])).rejects.toThrow()
  expect(http.put).not.toHaveBeenCalled()
})
it('requires safe versions and exact IDs before sending', async () => {
  await expect(api.read('9223372036854775808')).rejects.toThrow()
  await expect(
    api.save('1', Number.MAX_SAFE_INTEGER, { mode: 'UNKNOWN', venueIds: [] }),
  ).rejects.toThrow()
  expect(http.put).not.toHaveBeenCalled()
  expect(http.get).not.toHaveBeenCalled()
})
it.each([
  { page: 2, size: 20, total: 0, items: [] },
  { page: 1, size: 20, total: 1, items: [pref(), pref()] },
  { page: 1, size: 20, total: 2, items: [pref(), pref()] },
  { page: 1, size: 20, total: 0, items: [], userId: '1' },
])('rejects malformed private pages %#', async (p) => {
  vi.mocked(http.get).mockResolvedValue(response(p))
  await expect(api.list(1)).rejects.toThrow('响应无法核对')
})
it('catalog is project scoped, paginated, and rejects foreign metadata', async () => {
  vi.mocked(http.get).mockResolvedValue(
    response({ page: 2, size: 20, total: 21, items: [{ id: '3', code: 'POS', name: '合成场地' }] }),
  )
  await api.catalog('1', 2, '场地')
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/matching-cities/1/venues', {
    params: { page: 2, size: 20, keyword: '场地' },
  })
  vi.mocked(http.get).mockResolvedValue(response({ page: 1, size: 20, total: 1, items: [city] }))
  await expect(api.catalog('1', 1, '')).rejects.toThrow('响应无法核对')
})

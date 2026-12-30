import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { positionSettingsApi as api, validChoice, type Preference } from './api'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
const sport = { id: '1', code: 'SPORT', name: '合成项目', enabled: true }
const pref = (v = 0): Preference => ({
  version: v,
  mode: 'UNKNOWN',
  sport,
  sportSelected: true,
  positions: [],
})
const response = (data: unknown) => ({ data: { data } })
beforeEach(() => vi.resetAllMocks())
it('reads only the current session list and exact project ID', async () => {
  vi.mocked(http.get)
    .mockResolvedValueOnce(response({ page: 1, size: 20, total: 1, items: [pref()] }))
    .mockResolvedValueOnce(response(pref()))
  await api.list(1)
  await api.read('1')
  expect(http.get).toHaveBeenNthCalledWith(1, '/me/sport-position-preferences', {
    params: { page: 1 },
  })
  expect(http.get).toHaveBeenNthCalledWith(2, '/me/sport-position-preferences/1')
})
it('save contains no identity or consent and validates exact receipt', async () => {
  const positions = ['2', '10'].map((id) => ({ ...sport, id }))
  vi.mocked(http.put).mockResolvedValue(response({ ...pref(2), mode: 'SELECTED', positions }))
  await api.save('1', 1, { mode: 'SELECTED', positionIds: ['10', '2'] })
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/sport-position-preferences/1', {
    expectedVersion: 1,
    mode: 'SELECTED',
    positionIds: ['2', '10'],
  })
})
it.each([
  { ...pref(), actor: '2' },
  { ...pref(), sport: { ...sport, id: 1 } },
  { ...pref(), sport: { ...sport, email: 'private' } },
  { ...pref(), mode: 'ANY' },
  { ...pref(1), mode: 'SELECTED', positions: [] },
  { ...pref(1), sportSelected: 'true' },
  { ...pref(1), mode: 'SELECTED', positions: [sport, sport] },
  { ...pref(1), mode: 'SELECTED', positions: [{ ...sport, privateFile: 'secret' }] },
])('rejects extra private or inconsistent detail fields %#', async (p) => {
  vi.mocked(http.get).mockResolvedValue(response(p))
  await expect(api.read('1')).rejects.toThrow('响应无法核对')
})
it('rejects wrong project and mismatched successful writes', async () => {
  vi.mocked(http.get).mockResolvedValue(response({ ...pref(), sport: { ...sport, id: '2' } }))
  await expect(api.read('1')).rejects.toThrow('响应无法核对')
  vi.mocked(http.put).mockResolvedValue(response(pref(4)))
  await expect(api.save('1', 1, { mode: 'UNKNOWN', positionIds: [] })).rejects.toThrow(
    '响应无法核对',
  )
})
it.each([
  { mode: 'SELECTED', positionIds: [] },
  { mode: 'ANY', positionIds: ['1'] },
  { mode: 'SELECTED', positionIds: ['1', '1'] },
  { mode: 'SELECTED', positionIds: ['1', '2', '3', '4', '5', '6'] },
  { mode: 'SELECTED', positionIds: ['01'] },
])('does not send invalid choices %#', async (c) => {
  expect(validChoice(c as Parameters<typeof api.save>[2])).toBe(false)
  await expect(api.save('1', 1, c as Parameters<typeof api.save>[2])).rejects.toThrow()
  expect(http.put).not.toHaveBeenCalled()
})
it('requires safe versions and exact IDs before sending', async () => {
  await expect(api.read('9223372036854775808')).rejects.toThrow()
  await expect(
    api.save('1', Number.MAX_SAFE_INTEGER, { mode: 'UNKNOWN', positionIds: [] }),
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
    response({ page: 2, size: 20, total: 21, items: [{ id: '3', code: 'POS', name: '合成位置' }] }),
  )
  await api.catalog('1', 2, '位置')
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/matching-sports/1/positions', {
    params: { page: 2, size: 20, keyword: '位置' },
  })
  vi.mocked(http.get).mockResolvedValue(response({ page: 1, size: 20, total: 1, items: [sport] }))
  await expect(api.catalog('1', 1, '')).rejects.toThrow('响应无法核对')
})

import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { platformSettingsApi as api, validChoice, type Preference } from './api'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
const game = { id: '1', code: 'SPORT', name: '合成游戏', enabled: true }
const pref = (v = 0): Preference => ({
  version: v,
  mode: 'UNKNOWN',
  game,
  gameSelected: true,
  platforms: [],
})
const response = (data: unknown) => ({ data: { data } })
beforeEach(() => vi.resetAllMocks())
it('reads only the current session list and exact project ID', async () => {
  vi.mocked(http.get)
    .mockResolvedValueOnce(response({ page: 1, size: 20, total: 1, items: [pref()] }))
    .mockResolvedValueOnce(response(pref()))
  await api.list(1)
  await api.read('1')
  expect(http.get).toHaveBeenNthCalledWith(1, '/me/game-platform-preferences', {
    params: { page: 1 },
  })
  expect(http.get).toHaveBeenNthCalledWith(2, '/me/game-platform-preferences/1')
})
it('save contains no identity or consent and validates exact receipt', async () => {
  const platforms = ['2', '10'].map((id) => ({ ...game, id }))
  vi.mocked(http.put).mockResolvedValue(response({ ...pref(2), mode: 'SELECTED', platforms }))
  await api.save('1', 1, { mode: 'SELECTED', platformIds: ['10', '2'] })
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/game-platform-preferences/1', {
    expectedVersion: 1,
    mode: 'SELECTED',
    platformIds: ['2', '10'],
  })
})
it.each([
  { ...pref(), actor: '2' },
  { ...pref(), game: { ...game, id: 1 } },
  { ...pref(), game: { ...game, email: 'private' } },
  { ...pref(), mode: 'NONE' },
  { ...pref(1), mode: 'SELECTED', platforms: [] },
  { ...pref(1), gameSelected: 'true' },
  { ...pref(1), mode: 'SELECTED', platforms: [game, game] },
  { ...pref(1), mode: 'SELECTED', platforms: [{ ...game, privateFile: 'secret' }] },
])('rejects extra private or inconsistent detail fields %#', async (p) => {
  vi.mocked(http.get).mockResolvedValue(response(p))
  await expect(api.read('1')).rejects.toThrow('响应无法核对')
})
it('rejects wrong project and mismatched successful writes', async () => {
  vi.mocked(http.get).mockResolvedValue(response({ ...pref(), game: { ...game, id: '2' } }))
  await expect(api.read('1')).rejects.toThrow('响应无法核对')
  vi.mocked(http.put).mockResolvedValue(response(pref(4)))
  await expect(api.save('1', 1, { mode: 'UNKNOWN', platformIds: [] })).rejects.toThrow(
    '响应无法核对',
  )
})
it.each([
  { mode: 'SELECTED', platformIds: [] },
  { mode: 'NONE', platformIds: ['1'] },
  { mode: 'SELECTED', platformIds: ['1', '1'] },
  { mode: 'SELECTED', platformIds: ['1', '2', '3', '4', '5', '6'] },
  { mode: 'SELECTED', platformIds: ['01'] },
])('does not send invalid choices %#', async (c) => {
  expect(validChoice(c as Parameters<typeof api.save>[2])).toBe(false)
  await expect(api.save('1', 1, c as Parameters<typeof api.save>[2])).rejects.toThrow()
  expect(http.put).not.toHaveBeenCalled()
})
it('requires safe versions and exact IDs before sending', async () => {
  await expect(api.read('9223372036854775808')).rejects.toThrow()
  await expect(
    api.save('1', Number.MAX_SAFE_INTEGER, { mode: 'UNKNOWN', platformIds: [] }),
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
    response({ page: 2, size: 20, total: 21, items: [{ id: '3', code: 'POS', name: '合成平台' }] }),
  )
  await api.catalog('1', 2, '平台')
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/matching-games/1/platforms', {
    params: { page: 2, size: 20, keyword: '平台' },
  })
  vi.mocked(http.get).mockResolvedValue(response({ page: 1, size: 20, total: 1, items: [game] }))
  await expect(api.catalog('1', 1, '')).rejects.toThrow('响应无法核对')
})

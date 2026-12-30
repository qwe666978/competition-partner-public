import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { gamePreferenceApi as api } from './api'
import { sameIntent, validIntent, validId } from './model'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
const game = { id: '1', code: 'AA', name: '合成游戏', enabled: true }
const response = (data: unknown) => ({ data: { data } })
it('keeps missing and explicit none distinct, enforces five and exact string IDs', () => {
  expect(validIntent({ mode: 'UNKNOWN', gameIds: [] })).toBe(true)
  expect(validIntent({ mode: 'NONE', gameIds: [] })).toBe(true)
  expect(validIntent({ mode: 'SELECTED', gameIds: [] })).toBe(false)
  expect(validIntent({ mode: 'NONE', gameIds: ['1'] })).toBe(false)
  expect(validIntent({ mode: 'SELECTED', gameIds: ['1', '1'] })).toBe(false)
  expect(validIntent({ mode: 'SELECTED', gameIds: ['1', '2', '3', '4', '5', '6'] })).toBe(false)
  for (const id of ['0', '01', '-1', '9223372036854775808', 1]) expect(validId(id)).toBe(false)
  expect(
    sameIntent(
      { mode: 'SELECTED', gameIds: ['10', '2'] },
      { mode: 'SELECTED', gameIds: ['2', '10'] },
    ),
  ).toBe(true)
})
it('sends only the private intent body, numerically ordered, with no implicit grant', async () => {
  vi.mocked(http.put).mockResolvedValue(
    response({
      version: 2,
      mode: 'SELECTED',
      games: [
        { id: '2', code: 'AA', name: '合成乙', enabled: true },
        { id: '10', code: 'BB', name: '合成甲', enabled: true },
      ],
    }),
  )
  await api.saveIntent(1, { mode: 'SELECTED', gameIds: ['10', '2'] })
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/game-preference', {
    expectedVersion: 1,
    mode: 'SELECTED',
    gameIds: ['2', '10'],
  })
})
it.each([
  { version: 0, mode: 'NONE', games: [] },
  { version: 1, mode: 'SELECTED', games: [] },
  { version: 1, mode: 'UNKNOWN', games: [], userId: '2' },
  { version: 1, mode: 'SELECTED', games: [{ id: 1, code: 'AA', name: '合成', enabled: true }] },
])('rejects inconsistent intent response %#', async (value) => {
  vi.mocked(http.get).mockResolvedValue(response(value))
  await expect(api.readIntent()).rejects.toThrow('响应无法核对')
})
it('catalog is bounded and validates shape without inventing entries', async () => {
  vi.mocked(http.get).mockResolvedValue(response({ items: [], page: 2, size: 20, total: 0 }))
  await api.catalog(2, '合成')
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/matching-games', {
    params: { page: 2, size: 20, keyword: '合成' },
  })
  vi.mocked(http.get).mockResolvedValue(response({ items: [], page: 1, size: 20, total: 0 }))
  await expect(api.catalog(2, '')).rejects.toThrow('响应无法核对')
})
it.each([
  { version: 1, mode: 'SELECTED', games: [{ ...game, enabled: 'true' }] },
  { version: Number.MAX_SAFE_INTEGER + 1, mode: 'NONE', games: [] },
  { version: 1, mode: 'SELECTED', games: [game, game] },
  { version: 1, mode: 'SELECTED', games: [{ ...game, actorId: '9' }] },
  { version: 1, mode: 'SELECTED', games: [{ ...game, name: '合成\u200b' }] },
])('private malformed rows fail closed %#', async (value) => {
  vi.mocked(http.get).mockResolvedValue(response(value))
  await expect(api.readIntent()).rejects.toThrow('响应无法核对')
})
it.each([
  { version: 3, mode: 'NONE', games: [] },
  { version: 2, mode: 'UNKNOWN', games: [] },
  { version: 2, mode: 'SELECTED', games: [game] },
])('a successful receipt must match the exact intent and next version %#', async (value) => {
  vi.mocked(http.put).mockResolvedValue(response(value))
  await expect(api.saveIntent(1, { mode: 'NONE', gameIds: [] })).rejects.toThrow('响应无法核对')
  expect(http.put).toHaveBeenCalledTimes(1)
})
it('unsafe versions or invalid catalog requests never send HTTP', async () => {
  await expect(
    api.saveIntent(Number.MAX_SAFE_INTEGER, { mode: 'NONE', gameIds: [] }),
  ).rejects.toThrow('安全编辑')
  await expect(api.catalog(0, '')).rejects.toThrow()
  await expect(api.catalog(1, 'x'.repeat(61))).rejects.toThrow()
  expect(http.put).not.toHaveBeenCalled()
  expect(http.get).not.toHaveBeenCalled()
})
it('catalog responses cannot contain disabled flags, private IDs or inconsistent totals', async () => {
  for (const value of [
    { items: [game], page: 1, size: 20, total: 1 },
    { items: [{ id: '1', code: 'AA', name: '合成' }], page: 1, size: 20, total: 0 },
  ]) {
    vi.mocked(http.get).mockResolvedValue(response(value))
    await expect(api.catalog(1, '')).rejects.toThrow('响应无法核对')
  }
})

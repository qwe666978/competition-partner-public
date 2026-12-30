import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { sportSettingsApi as api } from './api'
import { sameIntent, validIntent, validId } from './model'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
const response = (data: unknown) => ({ data: { data } })
it('keeps missing and explicit none distinct, enforces five and exact string IDs', () => {
  expect(validIntent({ mode: 'UNKNOWN', sportIds: [] })).toBe(true)
  expect(validIntent({ mode: 'NONE', sportIds: [] })).toBe(true)
  expect(validIntent({ mode: 'SELECTED', sportIds: [] })).toBe(false)
  expect(validIntent({ mode: 'NONE', sportIds: ['1'] })).toBe(false)
  expect(validIntent({ mode: 'SELECTED', sportIds: ['1', '1'] })).toBe(false)
  expect(validIntent({ mode: 'SELECTED', sportIds: ['1', '2', '3', '4', '5', '6'] })).toBe(false)
  for (const id of ['0', '01', '-1', '9223372036854775808', 1]) expect(validId(id)).toBe(false)
  expect(
    sameIntent(
      { mode: 'SELECTED', sportIds: ['10', '2'] },
      { mode: 'SELECTED', sportIds: ['2', '10'] },
    ),
  ).toBe(true)
})
it('sends only the private intent body, numerically ordered, with no implicit grant', async () => {
  vi.mocked(http.put).mockResolvedValue(
    response({
      version: 2,
      mode: 'SELECTED',
      sports: [
        { id: '2', code: 'AA', name: '合成乙', enabled: true },
        { id: '10', code: 'BB', name: '合成甲', enabled: true },
      ],
    }),
  )
  await api.saveIntent(1, { mode: 'SELECTED', sportIds: ['10', '2'] })
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/sport-preference', {
    expectedVersion: 1,
    mode: 'SELECTED',
    sportIds: ['2', '10'],
  })
})
it('independent consent writes cannot include private choices or other authorization', async () => {
  vi.mocked(http.put).mockResolvedValue(response({ version: 1, useForMatching: true }))
  await api.saveConsent(0, true)
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/sport-matching-consent', {
    expectedVersion: 0,
    useForMatching: true,
  })
})
it.each([
  { version: 0, mode: 'NONE', sports: [] },
  { version: 1, mode: 'SELECTED', sports: [] },
  { version: 1, mode: 'UNKNOWN', sports: [], userId: '2' },
  { version: 1, mode: 'SELECTED', sports: [{ id: 1, code: 'AA', name: '合成', enabled: true }] },
])('rejects inconsistent intent response %#', async (value) => {
  vi.mocked(http.get).mockResolvedValue(response(value))
  await expect(api.readIntent()).rejects.toThrow('响应无法核对')
})
it.each([
  { version: 0, useForMatching: true },
  { version: 1, useForMatching: 'false' },
  { version: 1, useForMatching: false, actorId: '1' },
])('rejects unsafe consent response %#', async (value) => {
  vi.mocked(http.get).mockResolvedValue(response(value))
  await expect(api.readConsent()).rejects.toThrow('响应无法核对')
})
it('a mismatched successful response is uncertain, not silently accepted', async () => {
  vi.mocked(http.put).mockResolvedValue(response({ version: 2, useForMatching: false }))
  await expect(api.saveConsent(0, true)).rejects.toThrow('响应无法核对')
  await expect(
    api.saveIntent(Number.MAX_SAFE_INTEGER, { mode: 'NONE', sportIds: [] }),
  ).rejects.toThrow('安全编辑')
})
it('catalog is bounded and validates shape without inventing entries', async () => {
  vi.mocked(http.get).mockResolvedValue(response({ items: [], page: 2, size: 20, total: 0 }))
  await api.catalog(2, '合成')
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/matching-sports', {
    params: { page: 2, size: 20, keyword: '合成' },
  })
  vi.mocked(http.get).mockResolvedValue(response({ items: [], page: 1, size: 20, total: 0 }))
  await expect(api.catalog(2, '')).rejects.toThrow('响应无法核对')
})

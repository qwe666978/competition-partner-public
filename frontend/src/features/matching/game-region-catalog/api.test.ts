import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { regionCatalogApi as api, validCommand, type AdminRegion } from './api'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn(), put: vi.fn() },
}))
const entry: AdminRegion = {
  id: '8',
  gameId: '5',
  platformId: '6',
  code: 'SYNTH',
  name: '合成游戏',
  enabled: false,
  version: 1,
}
const response = (data: unknown) => ({ data: { data } })
beforeEach(() => vi.resetAllMocks())
it('rejects cross-parent rows, writes and receipts without sending a forged target', async () => {
  vi.mocked(http.get).mockResolvedValue(
    response({ items: [{ ...entry, gameId: '6' }], page: 1, size: 20, total: 1 }),
  )
  await expect(api.list('5', '6', 1, '')).rejects.toThrow('响应无法核对')
  await expect(
    api.write('6', '6', { kind: 'state', region: entry, enabled: true, reason: '核对' }),
  ).rejects.toThrow()
  expect(http.put).not.toHaveBeenCalled()
  vi.mocked(http.post).mockResolvedValue(response({ ...entry, gameId: '6' }))
  await expect(
    api.write('5', '6', { kind: 'create', code: 'SYNTH', name: entry.name, reason: '核对' }),
  ).rejects.toThrow('响应无法核对')
})
it('bounded admin reads and exact safe versions, string IDs and no private fields', async () => {
  vi.mocked(http.get).mockResolvedValue(response({ items: [entry], page: 2, size: 20, total: 21 }))
  expect((await api.list('5', '6', 2, '合成')).items).toEqual([entry])
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/admin/matching-games/5/platforms/6/regions', {
    params: { page: 2, size: 20, keyword: '合成' },
  })
})
it.each([
  { ...entry, id: 8 },
  { ...entry, version: 0 },
  { ...entry, version: Number.MAX_SAFE_INTEGER + 1 },
  { ...entry, enabled: 'false' },
  { ...entry, actorId: '1' },
  { ...entry, name: '隐藏\u200b' },
])('malformed row fails closed %#', async (value) => {
  vi.mocked(http.get).mockResolvedValue(response({ items: [value], page: 1, size: 20, total: 1 }))
  await expect(api.list('5', '6', 1, '')).rejects.toThrow('响应无法核对')
})
it.each([
  { items: [entry, entry], page: 1, size: 20, total: 2 },
  { items: [], page: 2, size: 20, total: 0 },
  { items: [], page: 1, size: 20, total: -1 },
])('invalid page rejected %#', async (value) => {
  vi.mocked(http.get).mockResolvedValue(response(value))
  await expect(api.list('5', '6', 1, '')).rejects.toThrow('响应无法核对')
})
it('create has no actor or enabled grant; canonical name and reason only', async () => {
  vi.mocked(http.post).mockResolvedValue(response(entry))
  await api.write('5', '6', {
    kind: 'create',
    code: 'SYNTH',
    name: ' 合成游戏 ',
    reason: ' 人工核对 ',
  })
  expect(http.post).toHaveBeenCalledExactlyOnceWith('/admin/matching-games/5/platforms/6/regions', {
    code: 'SYNTH',
    name: '合成游戏',
    reason: '人工核对',
  })
})
it('rename and state send expected versions, never code or identity', async () => {
  vi.mocked(http.put)
    .mockResolvedValueOnce(response({ ...entry, name: '改名', version: 2 }))
    .mockResolvedValueOnce(response({ ...entry, enabled: true, version: 2 }))
  await api.write('5', '6', { kind: 'name', region: entry, name: '改名', reason: '核对' })
  expect(http.put).toHaveBeenNthCalledWith(
    1,
    '/admin/matching-games/5/platforms/6/regions/8/name',
    {
      expectedVersion: 1,
      name: '改名',
      reason: '核对',
    },
  )
  await api.write('5', '6', { kind: 'state', region: entry, enabled: true, reason: '核对' })
  expect(http.put).toHaveBeenNthCalledWith(
    2,
    '/admin/matching-games/5/platforms/6/regions/8/state',
    {
      expectedVersion: 1,
      enabled: true,
      reason: '核对',
    },
  )
})
it.each([
  { ...entry, enabled: true },
  { ...entry, version: 2 },
  { ...entry, code: 'OTHER' },
])('successful create receipt must match intent %#', async (value) => {
  vi.mocked(http.post).mockResolvedValue(response(value))
  await expect(
    api.write('5', '6', { kind: 'create', code: 'SYNTH', name: '合成游戏', reason: '核对' }),
  ).rejects.toThrow('响应无法核对')
})
it('unsafe versions, unchanged commands, invalid codes or names cannot write', async () => {
  expect(validCommand({ kind: 'name', region: entry, name: entry.name, reason: '核对' })).toBe(
    false,
  )
  expect(validCommand({ kind: 'state', region: entry, enabled: false, reason: '核对' })).toBe(false)
  await expect(
    api.write('5', '6', {
      kind: 'name',
      region: { ...entry, version: Number.MAX_SAFE_INTEGER },
      name: '改名',
      reason: '核对',
    }),
  ).rejects.toThrow()
  await expect(
    api.write('5', '6', { kind: 'create', code: 'lower', name: '合成', reason: '核对' }),
  ).rejects.toThrow()
  await expect(
    api.write('5', '6', { kind: 'create', code: 'OK', name: '合成\n隐藏', reason: '核对' }),
  ).rejects.toThrow()
  expect(http.put).not.toHaveBeenCalled()
  expect(http.post).not.toHaveBeenCalled()
})
it('a sibling platform row or write receipt is rejected even in the same game', async () => {
  vi.mocked(http.get).mockResolvedValue(
    response({ items: [{ ...entry, platformId: '7' }], page: 1, size: 20, total: 1 }),
  )
  await expect(api.list('5', '6', 1, '')).rejects.toThrow('响应无法核对')
  await expect(
    api.write('5', '7', { kind: 'state', region: entry, enabled: true, reason: '核对' }),
  ).rejects.toThrow()
  expect(http.put).not.toHaveBeenCalled()
  vi.mocked(http.post).mockResolvedValue(response({ ...entry, platformId: '7' }))
  await expect(
    api.write('5', '6', { kind: 'create', code: 'SYNTH', name: entry.name, reason: '核对' }),
  ).rejects.toThrow('响应无法核对')
})

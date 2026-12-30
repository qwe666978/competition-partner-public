import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { scaleApi as api, validCommand, type ScaleCommand, type ScaleDetail } from './api'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn(), put: vi.fn() },
}))
const entry: ScaleDetail = {
  id: '8',
  sportId: '5',
  code: 'SYNTH_V1',
  name: '合成量表',
  enabled: false,
  version: 1,
  levelCount: 2,
  levels: [
    { index: 0, code: 'LEVEL_B', name: '合成乙' },
    { index: 1, code: 'LEVEL_A', name: '合成甲' },
  ],
}
const response = (data: unknown) => ({ data: { data } })
const row = {
  id: entry.id,
  sportId: entry.sportId,
  code: entry.code,
  name: entry.name,
  levelCount: 2,
  enabled: false,
  version: 1,
}
const create = (): ScaleCommand => ({
  kind: 'create',
  code: entry.code,
  name: ' 合成量表 ',
  levels: entry.levels.map((l) => ({ code: l.code, name: l.name })),
  reason: ' 核对 ',
})
beforeEach(() => vi.resetAllMocks())
it('reads bounded list and explicit detail with no user identity', async () => {
  vi.mocked(http.get)
    .mockResolvedValueOnce(response({ items: [row], page: 2, size: 20, total: 21 }))
    .mockResolvedValueOnce(response(entry))
  expect((await api.list('5', 2, '合成')).items).toEqual([row])
  expect(http.get).toHaveBeenNthCalledWith(1, '/admin/matching-sports/5/level-scales', {
    params: { page: 2, size: 20, keyword: '合成' },
  })
  expect(await api.detail('5', '8')).toEqual(entry)
  expect(http.get).toHaveBeenNthCalledWith(2, '/admin/matching-sports/5/level-scales/8')
})
it.each([
  { ...row, id: 8 },
  { ...row, sportId: '6' },
  { ...row, actorId: '1' },
  { ...row, levelCount: 1 },
  { ...row, levelCount: 21 },
  { ...row, enabled: 'true' },
  { ...row, version: Number.MAX_SAFE_INTEGER + 1 },
])('rejects malformed summaries %#', async (value) => {
  vi.mocked(http.get).mockResolvedValue(response({ items: [value], page: 1, size: 20, total: 1 }))
  await expect(api.list('5', 1, '')).rejects.toThrow('响应无法核对')
})
it.each([
  { items: [row, row], page: 1, size: 20, total: 2 },
  { items: [], page: 1, size: 20, total: 1 },
  { items: [], page: 2, size: 20, total: 0 },
  {
    items: [
      { ...row, enabled: true },
      { ...row, id: '9', code: 'OTHER', enabled: true },
    ],
    page: 1,
    size: 20,
    total: 2,
  },
])('rejects duplicate, inconsistent and double enabled pages %#', async (value) => {
  vi.mocked(http.get).mockResolvedValue(response(value))
  await expect(api.list('5', 1, '')).rejects.toThrow('响应无法核对')
})
it.each([
  { ...entry, id: '9' },
  { ...entry, sportId: '6' },
  { ...entry, levels: entry.levels.slice(1) },
  { ...entry, levels: [entry.levels[1], entry.levels[0]] },
  { ...entry, levels: [entry.levels[0], { ...entry.levels[1], code: 'LEVEL_B' }] },
  { ...entry, levels: [{ ...entry.levels[0], proof: 'private' }, entry.levels[1]] },
])('rejects wrong or noncontinuous definitions %#', async (value) => {
  vi.mocked(http.get).mockResolvedValue(response(value))
  await expect(api.detail('5', '8')).rejects.toThrow('响应无法核对')
})
it('creates only canonical explicit definition without indexes or enabled flag', async () => {
  vi.mocked(http.post).mockResolvedValue(response(entry))
  await api.write('5', create())
  expect(http.post).toHaveBeenCalledExactlyOnceWith('/admin/matching-sports/5/level-scales', {
    code: entry.code,
    name: entry.name,
    levels: [
      { code: 'LEVEL_B', name: '合成乙' },
      { code: 'LEVEL_A', name: '合成甲' },
    ],
    reason: '核对',
  })
})
it('state sends only version, chosen state and reason', async () => {
  vi.mocked(http.put).mockResolvedValue(response({ ...entry, enabled: true, version: 2 }))
  await api.write('5', { kind: 'state', scale: entry, enabled: true, reason: '核对' })
  expect(http.put).toHaveBeenCalledExactlyOnceWith(
    '/admin/matching-sports/5/level-scales/8/state',
    { expectedVersion: 1, enabled: true, reason: '核对' },
  )
})
it.each([
  { ...entry, enabled: true },
  { ...entry, code: 'OTHER' },
  { ...entry, version: 2 },
  { ...entry, levels: [{ ...entry.levels[0], name: '不同' }, entry.levels[1]] },
])('create receipt must reflect exact intent %#', async (value) => {
  vi.mocked(http.post).mockResolvedValue(response(value))
  await expect(api.write('5', create())).rejects.toThrow('响应无法核对')
})
it('state cannot rewrite definition through a successful receipt', async () => {
  vi.mocked(http.put).mockResolvedValue(
    response({ ...entry, enabled: true, version: 2, name: '被改写' }),
  )
  await expect(
    api.write('5', { kind: 'state', scale: entry, enabled: true, reason: '核对' }),
  ).rejects.toThrow('响应无法核对')
})
it('invalid targets, unchanged states and unsafe versions are not sent', async () => {
  await expect(api.detail('5', '../9')).rejects.toThrow()
  await expect(api.list('5', 0, '')).rejects.toThrow()
  await expect(
    api.write('6', { kind: 'state', scale: entry, enabled: true, reason: '核对' }),
  ).rejects.toThrow()
  expect(validCommand({ kind: 'state', scale: entry, enabled: false, reason: '核对' })).toBe(false)
  expect(
    validCommand({
      kind: 'state',
      scale: { ...entry, version: Number.MAX_SAFE_INTEGER },
      enabled: true,
      reason: '核对',
    }),
  ).toBe(false)
  expect(http.get).not.toHaveBeenCalled()
  expect(http.put).not.toHaveBeenCalled()
})
it('draft validation requires distinct 2 to 20 stable codes, labels and reason', () => {
  const c = create()
  if (c.kind !== 'create') throw Error('fixture')
  for (const value of [
    { ...c, levels: [] },
    { ...c, levels: Array(21).fill(c.levels[0]) },
    { ...c, levels: [c.levels[0]!, c.levels[0]!] },
    { ...c, name: '隐\u200b藏' },
    { ...c, reason: '' },
  ])
    expect(validCommand(value)).toBe(false)
  expect(
    validCommand({
      ...c,
      levels: Array.from({ length: 20 }, (_, i) => ({ code: 'LEVEL_' + i, name: '合成' + i })),
    }),
  ).toBe(true)
})

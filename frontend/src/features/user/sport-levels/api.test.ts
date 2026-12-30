import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import {
  levelSettingsApi as api,
  sameChoice,
  toChoice,
  validChoice,
  type Preference,
  type Available,
} from './api'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
const sport = { id: '1', code: 'SPORT', name: '合成运动', enabled: true }
const p: Preference = { version: 0, mode: 'UNKNOWN', sport, sportSelected: true, selection: null }
const a: Available = {
  sportId: '1',
  scale: {
    id: '10',
    code: 'SCALE_V1',
    name: '合成量表',
    levels: Array.from({ length: 20 }, (_, i) => ({
      index: i,
      code: 'LEVEL_' + i,
      name: '合成等级' + i,
    })),
  },
}
const selected = (v = 1, n = 0): Preference => ({
  ...p,
  version: v,
  mode: 'SELECTED',
  selection: {
    scaleId: '10',
    scaleCode: 'SCALE_V1',
    scaleName: '合成量表',
    scaleEnabled: true,
    level: a.scale!.levels[n]!,
  },
})
const response = (data: unknown) => ({ data: { data } })
beforeEach(() => vi.resetAllMocks())
it('reads only own bounded contexts and specified project', async () => {
  vi.mocked(http.get)
    .mockResolvedValueOnce(response({ items: [p], page: 1, size: 20, total: 1 }))
    .mockResolvedValueOnce(response(p))
  expect((await api.list(1)).items).toEqual([p])
  expect(await api.read('1')).toEqual(p)
  expect(http.get).toHaveBeenNthCalledWith(1, '/me/sport-level-preferences', {
    params: { page: 1 },
  })
  expect(http.get).toHaveBeenNthCalledWith(2, '/me/sport-level-preferences/1')
})
it('keeps explicit index zero different from missing and reads highest valid index', async () => {
  expect(validChoice({ mode: 'SELECTED', scaleId: '10', levelIndex: 0 })).toBe(true)
  expect(sameChoice(toChoice(p), toChoice(selected()))).toBe(false)
  vi.mocked(http.get).mockResolvedValue(response(selected(1, 19)))
  expect((await api.read('1')).selection?.level.index).toBe(19)
})
it.each([
  { ...p, sport: { ...sport, id: 1 } },
  { ...p, sportSelected: 'true' },
  { ...p, version: Number.MAX_SAFE_INTEGER + 1 },
  { ...p, userId: '2' },
  { ...p, mode: 'NONE' },
  { ...p, selection: selected().selection },
  { ...selected(), version: 0 },
  { ...selected(), selection: { ...selected().selection, score: 100 } },
  {
    ...selected(),
    selection: { ...selected().selection, level: { index: '0', code: 'LEVEL_0', name: '合成' } },
  },
])('private malformed or overbroad response fails closed %#', async (value) => {
  vi.mocked(http.get).mockResolvedValue(response(value))
  await expect(api.read('1')).rejects.toThrow('响应无法核对')
})
it('accepts only minimal enabled scale definition and explicit no active scale', async () => {
  vi.mocked(http.get)
    .mockResolvedValueOnce(response(a))
    .mockResolvedValueOnce(response({ sportId: '1', scale: null }))
  expect((await api.available('1')).scale?.levels).toHaveLength(20)
  expect(await api.available('1')).toEqual({ sportId: '1', scale: null })
  expect(http.get).toHaveBeenCalledWith('/me/sport-level-preferences/1/available-scale')
})
it.each([
  { ...a, sportId: '2' },
  { ...a, owner: '2' },
  { ...a, scale: { ...a.scale, version: 1 } },
  { ...a, scale: { ...a.scale, levels: [] } },
  { ...a, scale: { ...a.scale, levels: a.scale!.levels.slice(0, 1) } },
  {
    ...a,
    scale: {
      ...a.scale,
      levels: [...a.scale!.levels, { index: 20, code: 'LEVEL_20', name: '合成' }],
    },
  },
  { ...a, scale: { ...a.scale, levels: [a.scale!.levels[1], a.scale!.levels[0]] } },
  {
    ...a,
    scale: { ...a.scale, levels: [a.scale!.levels[0], { ...a.scale!.levels[1], code: 'LEVEL_0' }] },
  },
])('invalid or unrelated available scale is rejected %#', async (value) => {
  vi.mocked(http.get).mockResolvedValue(response(value))
  await expect(api.available('1')).rejects.toThrow('响应无法核对')
})
it('sends exact confirmed choice with no operator or consent flags', async () => {
  vi.mocked(http.put).mockResolvedValue(response(selected()))
  await api.save('1', 0, toChoice(selected()))
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/sport-level-preferences/1', {
    expectedVersion: 0,
    mode: 'SELECTED',
    scaleId: '10',
    levelIndex: 0,
    confirmed: true,
  })
})
it('clears with explicit nulls while preserving unavailable historical context', async () => {
  vi.mocked(http.put).mockResolvedValue(
    response({ ...p, version: 2, sportSelected: false, sport: { ...sport, enabled: false } }),
  )
  await api.save('1', 1, toChoice(p))
  expect(http.put).toHaveBeenCalledWith('/me/sport-level-preferences/1', {
    expectedVersion: 1,
    mode: 'UNKNOWN',
    scaleId: null,
    levelIndex: null,
    confirmed: true,
  })
})
it.each([
  { ...selected(), version: 2 },
  { ...selected(), sport: { ...sport, id: '2' } },
  { ...selected(), sportSelected: false },
  { ...selected(), selection: { ...selected().selection, scaleId: '11' } },
])('save receipt must match exact project, version and choice %#', async (value) => {
  vi.mocked(http.put).mockResolvedValue(response(value))
  await expect(api.save('1', 0, toChoice(selected()))).rejects.toThrow('响应无法核对')
})
it.each([
  { items: [p, p], page: 1, size: 20, total: 2 },
  { items: [], page: 1, size: 20, total: 1 },
  { items: [], page: 2, size: 20, total: 0 },
  { items: [], page: 1, size: 20, total: -1 },
])('inconsistent private pagination is rejected %#', async (value) => {
  vi.mocked(http.get).mockResolvedValue(response(value))
  await expect(api.list(1)).rejects.toThrow('响应无法核对')
})
it('unsafe inputs are never sent', async () => {
  for (const value of [
    { mode: 'UNKNOWN' as const, scaleId: '10', levelIndex: null },
    { mode: 'SELECTED' as const, scaleId: '10', levelIndex: null },
    { mode: 'SELECTED' as const, scaleId: '10', levelIndex: 20 },
  ])
    expect(validChoice(value)).toBe(false)
  await expect(api.list(0)).rejects.toThrow()
  await expect(api.read('../2')).rejects.toThrow()
  await expect(api.save('1', Number.MAX_SAFE_INTEGER, toChoice(p))).rejects.toThrow()
  expect(http.get).not.toHaveBeenCalled()
  expect(http.put).not.toHaveBeenCalled()
})

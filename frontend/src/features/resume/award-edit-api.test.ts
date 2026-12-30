import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import { experienceApi } from './api'
import { awardApi } from './award-api'
import { item } from './testFixtures'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), patch: vi.fn() },
}))
vi.mock('./api', () => ({ experienceApi: { detail: vi.fn() } }))
const a = {
    awardId: '22222222-2222-4222-8222-222222222222',
    name: '合成A',
    levelText: '',
    awardedOn: null,
    sourceType: 'USER_CLAIM' as const,
    createdAt: '2026-11-22T00:00:00Z',
  },
  b = { ...a, awardId: '33333333-3333-4333-8333-333333333333', name: '合成B' }
const body = { expectedVersion: 2, name: '修订名称', levelText: '', awardedOn: null }
const response = (awards: unknown[], version = 3) => ({
  data: { data: { experienceId: item.id, version, awards } },
})
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(experienceApi.detail).mockResolvedValue({ ...item, version: 2 })
})
it('selects target only from validated own current context', async () => {
  vi.mocked(http.get).mockResolvedValue(response([a, b], 2))
  expect((await awardApi.editContext(item.id, a.awardId)).selected).toEqual(a)
  await expect(awardApi.editContext(item.id, 'foreign')).rejects.toMatchObject({ status: 404 })
})
it('sends exact target and minimal body, checks cleared date and preserved peers', async () => {
  vi.mocked(http.patch).mockResolvedValue(response([{ ...a, ...body }, b]))
  expect((await awardApi.update(item.id, a.awardId, body, 'original-key', [a, b])).version).toBe(3)
  expect(http.patch).toHaveBeenCalledWith(`/me/experiences/${item.id}/awards/${a.awardId}`, body, {
    headers: { 'Idempotency-Key': 'original-key' },
  })
})
it.each(['identity', 'time', 'peer', 'missing', 'extra', 'content', 'version'])(
  'rejects wrong %s receipt',
  async (defect) => {
    let awards: unknown[] = [{ ...a, name: body.name }, b]
    if (defect === 'identity')
      awards = [{ ...a, name: body.name, awardId: '44444444-4444-4444-8444-444444444444' }, b]
    if (defect === 'time')
      awards = [{ ...a, name: body.name, createdAt: '2026-11-23T00:00:00Z' }, b]
    if (defect === 'peer')
      awards = [
        { ...a, name: body.name },
        { ...b, name: 'other change' },
      ]
    if (defect === 'missing') awards = [{ ...a, name: body.name }]
    if (defect === 'extra') awards.push({ ...b, awardId: '44444444-4444-4444-8444-444444444444' })
    if (defect === 'content') awards = [a, b]
    vi.mocked(http.patch).mockResolvedValue(response(awards, defect === 'version' ? 4 : 3))
    await expect(awardApi.update(item.id, a.awardId, body, 'key', [a, b])).rejects.toThrow()
  },
)

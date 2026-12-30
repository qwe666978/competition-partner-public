import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import { awardApi } from './award-api'
import { item } from './testFixtures'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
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
const body = { expectedVersion: 2 }
const response = (awards: unknown[], version = 3) => ({
  data: { data: { experienceId: item.id, version, awards } },
})
beforeEach(() => vi.resetAllMocks())
it('sends minimal removal command and preserves the other award', async () => {
  vi.mocked(http.post).mockResolvedValue(response([b]))
  expect((await awardApi.remove(item.id, a.awardId, body, 'original-key', [a, b])).awards).toEqual([
    b,
  ])
  expect(http.post).toHaveBeenCalledWith(
    `/me/experiences/${item.id}/awards/${a.awardId}/remove`,
    body,
    { headers: { 'Idempotency-Key': 'original-key' } },
  )
})
it('accepts empty list after removing the last award', async () => {
  vi.mocked(http.post).mockResolvedValue(response([]))
  expect((await awardApi.remove(item.id, a.awardId, body, 'key', [a])).awards).toEqual([])
})
it.each([
  'retained-target',
  'peer-name',
  'peer-time',
  'peer-identity',
  'missing-peer',
  'extra',
  'version',
  'source',
])('rejects %s removal receipt', async (defect) => {
  let awards: unknown[] = [b]
  if (defect === 'retained-target') awards = [a]
  if (defect === 'peer-name') awards = [{ ...b, name: 'changed' }]
  if (defect === 'peer-time') awards = [{ ...b, createdAt: '2026-11-23T00:00:00Z' }]
  if (defect === 'peer-identity')
    awards = [{ ...b, awardId: '44444444-4444-4444-8444-444444444444' }]
  if (defect === 'missing-peer') awards = []
  if (defect === 'extra') awards = [b, a]
  if (defect === 'source') awards = [{ ...b, sourceType: 'VERIFIED' }]
  vi.mocked(http.post).mockResolvedValue(response(awards, defect === 'version' ? 4 : 3))
  await expect(awardApi.remove(item.id, a.awardId, body, 'key', [a, b])).rejects.toThrow()
})
it('rejects unknown original target even when response shape otherwise matches', async () => {
  vi.mocked(http.post).mockResolvedValue(response([]))
  await expect(awardApi.remove(item.id, a.awardId, body, 'key', [b])).rejects.toThrow()
})

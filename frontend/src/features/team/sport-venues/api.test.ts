import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { teamVenueApi as api } from './api'
import { empty, updateBody, isVenueRule, isVenueSnapshot } from './model'
import { context, selected, city, venues } from './testFixtures'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
const response = (data: unknown) => ({ data: { data } })
it('separates absent snapshots from explicit unknown and current disabled choices', () => {
  expect(isVenueRule(undefined)).toBe(false)
  expect(isVenueSnapshot({ mode: 'UNKNOWN', city: null, venues: [] })).toBe(true)
  const disabled = { ...selected, city: { ...city, enabled: false } }
  expect(isVenueRule(disabled)).toBe(true)
  expect(isVenueSnapshot(disabled)).toBe(false)
  expect(isVenueSnapshot(selected)).toBe(true)
})
it.each([
  { mode: 'UNKNOWN', city, venues: [] },
  { ...selected, venues: [] },
  { ...selected, venues: [...venues] },
  { ...selected, venues: [venues[0], venues[0]] },
  { ...selected, userId: '1' },
  { ...selected, city: { ...city, latitude: 1 } },
  { ...selected, venues: [{ ...venues[0], fileId: '1' }] },
  { ...selected, venues: [{ ...venues[0], id: 201 }] },
  { ...selected, city: { ...city, enabled: 'true' } },
])('rejects incomplete or expanded private/snapshot projections %#', (value) => {
  expect(isVenueRule(value)).toBe(false)
})
it('canonical body includes only choice and version, with stable numeric sorting', () => {
  expect(updateBody(1, { mode: 'SELECTED', cityId: '101', venueIds: ['11', '2'] })).toEqual({
    expectedVersion: 1,
    mode: 'SELECTED',
    cityId: '101',
    venueIds: ['2', '11'],
  })
  expect(updateBody(1, empty())).toEqual({
    expectedVersion: 1,
    mode: 'UNKNOWN',
    cityId: null,
    venueIds: [],
  })
  expect(() => updateBody(0, empty())).toThrow()
  expect(() => updateBody(Number.MAX_SAFE_INTEGER, empty())).toThrow()
  expect(() => updateBody(1, { ...empty(), cityId: '1' })).toThrow()
})
it('reads stopped current choices but refuses wrong team or malformed envelope', async () => {
  vi.mocked(http.get).mockResolvedValue(
    response({
      ...context.draft,
      sportVenueRequirement: { ...selected, city: { ...city, enabled: false } },
    }),
  )
  expect((await api.read('11')).sportVenueRequirement.city?.enabled).toBe(false)
  expect(http.get).toHaveBeenCalledWith('/me/teams/11/sport-venue-draft')
  for (const change of [
    { teamId: '12' },
    { teamVersion: 0 },
    { sportVenueRequirement: undefined },
    { actorId: '1' },
  ]) {
    vi.mocked(http.get).mockResolvedValue(response({ ...context.draft, ...change }))
    await expect(api.read('11')).rejects.toThrow('完整核对')
  }
})
it('saves exact canonical request and validates the exact receipt', async () => {
  vi.mocked(http.put).mockResolvedValue(response({ id: '11', version: 2, lifecycle: 'ACTIVE' }))
  await api.save('11', updateBody(1, empty()), 'team-venue-key-123456')
  expect(http.put).toHaveBeenCalledExactlyOnceWith(
    '/me/teams/11/sport-venue-draft',
    { expectedVersion: 1, ...empty() },
    { headers: { 'Idempotency-Key': 'team-venue-key-123456' } },
  )
  for (const change of [
    { version: 3 },
    { id: '12' },
    { lifecycle: 'DISSOLVED' },
    { cityId: '101' },
  ]) {
    vi.mocked(http.put).mockResolvedValue(
      response({ id: '11', version: 2, lifecycle: 'ACTIVE', ...change }),
    )
    await expect(api.save('11', updateBody(1, empty()), 'team-venue-key-123456')).rejects.toThrow(
      '完整核对',
    )
  }
})
it('refuses invalid route or operation key before networking', async () => {
  await expect(api.read('01')).rejects.toThrow('编号')
  await expect(api.save('11', updateBody(1, empty()), 'short')).rejects.toThrow('操作键')
  expect(http.get).not.toHaveBeenCalled()
  expect(http.put).not.toHaveBeenCalled()
})

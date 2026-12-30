import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { teamApi } from '../api'
import { matchingProfileApi } from '../../user/matching-profile/api'
import { moderationApi } from '../../competition/moderation/api'
import { teamMatchingApi, consistent, editable } from './api'
import { canonicalTags, isMatchingTags } from './tags'
import { context, catalog } from './testFixtures'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
vi.mock('../api', () => ({ teamApi: { detail: vi.fn() } }))
vi.mock('../../user/matching-profile/api', () => ({ matchingProfileApi: { options: vi.fn() } }))
vi.mock('../../competition/moderation/api', () => ({ moderationApi: { publicDetail: vi.fn() } }))
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(http.get).mockResolvedValue({ data: { data: structuredClone(context.draft) } })
  vi.mocked(teamApi.detail).mockResolvedValue(structuredClone(context.team))
  vi.mocked(matchingProfileApi.options).mockResolvedValue(structuredClone(catalog))
  vi.mocked(moderationApi.publicDetail).mockResolvedValue(structuredClone(context.source!))
})
it('validates controlled sets, unknown remains empty and canonical sorting does not mutate', () => {
  expect(isMatchingTags({ goals: [], cooperationPreferences: [] })).toBe(true)
  const value = { goals: ['LEARNING', 'AWARD'], cooperationPreferences: ['STRUCTURED', 'ASYNC'] }
  expect(canonicalTags(value)).toEqual({
    goals: ['AWARD', 'LEARNING'],
    cooperationPreferences: ['ASYNC', 'STRUCTURED'],
  })
  expect(value.goals).toEqual(['LEARNING', 'AWARD'])
})
it.each([
  null,
  {},
  { goals: ['AWARD', 'AWARD'], cooperationPreferences: [] },
  { goals: ['__proto__'], cooperationPreferences: [] },
  { goals: [], cooperationPreferences: ['<img>'] },
  { goals: 'AWARD', cooperationPreferences: [] },
])('rejects malformed matching %j', (value) => expect(isMatchingTags(value)).toBe(false))
it('encodes id and reads only captain endpoint', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...context.draft, teamId: '11/x' } } })
  await teamMatchingApi.read('11/x')
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/me/teams/11%2Fx/matching-draft')
})
it.each([
  { teamId: '12' },
  { teamVersion: 0 },
  { teamVersion: 1.5 },
  { reviewStatus: 'UNKNOWN' },
  { lifecycle: 'UNKNOWN' },
  { matching: null },
])('rejects malformed draft %j', async (change) => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...context.draft, ...change } } })
  await expect(teamMatchingApi.read('11')).rejects.toMatchObject({ status: 502 })
})
it('does not read secondary private data before captain authorization', async () => {
  vi.mocked(http.get).mockRejectedValue(new Error('404'))
  await expect(teamMatchingApi.context('11')).rejects.toThrow()
  expect(teamApi.detail).not.toHaveBeenCalled()
  expect(matchingProfileApi.options).not.toHaveBeenCalled()
})
it('source failure is readonly and never falls back to an invented source', async () => {
  vi.mocked(moderationApi.publicDetail).mockRejectedValue(new Error('unavailable'))
  const result = await teamMatchingApi.context('11')
  expect(result.source).toBeNull()
  expect(result.sourceError).toContain('无法读取')
  expect(editable(result, '11')).toBe(false)
})
it.each(['missing', 'duplicate', 'unknown'])('rejects %s server options', async (kind) => {
  const options = structuredClone(catalog)
  if (kind === 'missing') options.goals.pop()
  if (kind === 'duplicate') options.goals[1] = options.goals[0]!
  if (kind === 'unknown') options.goals[0]!.code = 'UNKNOWN'
  vi.mocked(matchingProfileApi.options).mockResolvedValue(options)
  await expect(teamMatchingApi.context('11')).rejects.toMatchObject({ status: 502 })
})
it('sends only version and explicit tags with operation key; verifies receipt', async () => {
  const body = { expectedVersion: 1, goals: ['AWARD'], cooperationPreferences: [] }
  vi.mocked(http.put).mockResolvedValue({
    data: { data: { id: '11', version: 2, lifecycle: 'ACTIVE' } },
  })
  await teamMatchingApi.save('11', body, 'test-key')
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/teams/11/matching-draft', body, {
    headers: { 'Idempotency-Key': 'test-key' },
  })
})
it.each([
  { id: '12', version: 2, lifecycle: 'ACTIVE' },
  { id: '11', version: 1, lifecycle: 'ACTIVE' },
  { id: '11', version: 3, lifecycle: 'ACTIVE' },
  null,
])('does not treat malformed receipt %j as success', async (receipt) => {
  vi.mocked(http.put).mockResolvedValue({ data: { data: receipt } })
  await expect(
    teamMatchingApi.save(
      '11',
      { expectedVersion: 1, goals: [], cooperationPreferences: [] },
      'key',
    ),
  ).rejects.toMatchObject({ status: 502 })
})
it('requires shared version, status and source consistency', () => {
  expect(consistent(context, '11')).toBe(true)
  expect(editable(context, '11')).toBe(true)
  for (const change of [
    { version: 2 },
    { reviewStatus: 'PENDING' },
    { lifecycle: 'COMPLETED' },
    { memberCount: 4 },
    { recruitmentDeadline: '2000-01-01' },
  ]) {
    const value = structuredClone(context)
    Object.assign(value.team, change)
    expect(editable(value, '11')).toBe(false)
  }
  expect(editable({ ...context, source: { ...context.source!, revisionId: '99' } }, '11')).toBe(
    false,
  )
  expect(
    editable(
      {
        ...context,
        source: { ...context.source!, content: { ...context.source!.content, minMembers: null } },
      },
      '11',
    ),
  ).toBe(false)
})

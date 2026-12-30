import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { teamApi } from '../api'
import { moderationApi } from '../../competition/moderation/api'
import { teamScheduleApi } from './api'
import { context, slot } from './testFixtures'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
vi.mock('../api', () => ({ teamApi: { detail: vi.fn() } }))
vi.mock('../../competition/moderation/api', () => ({ moderationApi: { publicDetail: vi.fn() } }))
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(http.get).mockResolvedValue({ data: { data: structuredClone(context.draft) } })
  vi.mocked(teamApi.detail).mockResolvedValue(context.team)
  vi.mocked(moderationApi.publicDetail).mockResolvedValue(context.source!)
})
it('encodes id and strips unapproved response fields', async () => {
  vi.mocked(http.get).mockResolvedValue({
    data: {
      data: {
        ...context.draft,
        teamId: '11/x',
        actorId: 'hidden',
        schedule: { timeZone: 'Asia/Shanghai', availability: [{ ...slot, memberId: 'hidden' }] },
      },
    },
  })
  const value = await teamScheduleApi.read('11/x')
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/me/teams/11%2Fx/schedule-draft')
  expect(value).not.toHaveProperty('actorId')
  expect(value.schedule.availability[0]).not.toHaveProperty('memberId')
})
it.each([
  { teamId: '12' },
  { teamVersion: 0 },
  { teamVersion: 1.5 },
  { teamVersion: Number.MAX_SAFE_INTEGER + 1 },
  { reviewStatus: 'UNKNOWN' },
  { lifecycle: 'UNKNOWN' },
  { schedule: undefined },
  { schedule: { timeZone: null, availability: [slot] } },
])('rejects malformed draft %j', async (fields) => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...context.draft, ...fields } } })
  await expect(teamScheduleApi.read('11')).rejects.toMatchObject({ status: 502 })
})
it('checks captain authorization before fetching team/source and never requests a personal profile', async () => {
  vi.mocked(http.get).mockRejectedValue(new Error('404'))
  await expect(teamScheduleApi.context('11')).rejects.toThrow()
  expect(teamApi.detail).not.toHaveBeenCalled()
  expect(moderationApi.publicDetail).not.toHaveBeenCalled()
})
it('source failure remains readonly without fabricated fallback', async () => {
  vi.mocked(moderationApi.publicDetail).mockRejectedValue(new Error('unavailable'))
  const value = await teamScheduleApi.context('11')
  expect(value.source).toBeNull()
  expect(value.sourceError).toContain('无法读取')
})
it('writes only the explicit version, timezone and bounded intervals using the operation key', async () => {
  const body = { expectedVersion: 1, timeZone: 'Asia/Shanghai', availability: [slot] }
  vi.mocked(http.put).mockResolvedValue({
    data: { data: { id: '11', version: 2, lifecycle: 'ACTIVE' } },
  })
  await teamScheduleApi.save('11', body, 'key')
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/teams/11/schedule-draft', body, {
    headers: { 'Idempotency-Key': 'key' },
  })
})
it.each([
  null,
  { id: '12', version: 2, lifecycle: 'ACTIVE' },
  { id: '11', version: 1, lifecycle: 'ACTIVE' },
  { id: '11', version: 3, lifecycle: 'ACTIVE' },
  { id: '11', version: 2, lifecycle: 'COMPLETED' },
])('malformed receipt %j is an uncertain result', async (receipt) => {
  vi.mocked(http.put).mockResolvedValue({ data: { data: receipt } })
  await expect(
    teamScheduleApi.save('11', { expectedVersion: 1, timeZone: 'UTC', availability: [] }, 'key'),
  ).rejects.toMatchObject({ status: 502 })
})

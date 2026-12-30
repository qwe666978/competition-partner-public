import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import { eligibilityApi, projectEligibility } from './eligibility-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
it('accepts available submit only with eligible state', () => {
  expect(projectEligibility({ ...sample(), submissionAvailable: true }).submissionAvailable).toBe(
    true,
  )
})
const sample = () => ({
  state: 'ELIGIBLE',
  policyVersion: 'P10_V1',
  submissionAvailable: false,
  terminationAt: '2026-11-01T00:00:00.123456Z',
  opensAt: '2026-11-03T00:00:00.123456Z',
  closesAt: '2026-12-01T00:00:00.123456Z',
})
it.each(['ALREADY_REVIEWED', 'COOLING_OFF', 'ELIGIBLE', 'WINDOW_EXPIRED'])(
  'projects %s to least fields',
  (state) =>
    expect(
      projectEligibility({ ...sample(), state, scores: [5], oppositeSubmitted: true }),
    ).toEqual({ ...sample(), state }),
)
it('unprepared requires null dates', () =>
  expect(
    projectEligibility({
      ...sample(),
      state: 'PREPARATION_REQUIRED',
      terminationAt: null,
      opensAt: null,
      closesAt: null,
    }).opensAt,
  ).toBeNull())
it.each([
  { submissionAvailable: true, state: 'COOLING_OFF' },
  { submissionAvailable: 'false' },
  { submissionAvailable: null },
  { state: 'READY' },
  { policyVersion: 'OTHER' },
  { opensAt: '2026-11-03T00:00:00.123457Z' },
  { state: 'PREPARATION_REQUIRED' },
])('rejects unsafe contract %j', (change) =>
  expect(() => projectEligibility({ ...sample(), ...change })).toThrow(),
)
it('reads only own target with exact long string', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: sample() } })
  await eligibilityApi.read('9223372036854775807', '2')
  expect(http.get).toHaveBeenCalledWith('/me/teams/9223372036854775807/reviews/2/eligibility')
})
it('bad ids fail before network', async () => {
  await expect(eligibilityApi.read('11', '0')).rejects.toThrow()
  expect(http.get).not.toHaveBeenCalled()
})

import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { context, readPreview } from './api'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn() },
}))
const value = {
  teamId: '11',
  recruitmentVersion: 3,
  positionCode: 'DEV',
  evaluatedAt: '2026-11-20T00:00:00Z',
  ruleVersion: 'rule-v1',
  status: 'NEEDS_CONFIRMATION',
  message: '条件待确认',
}
const input = context('11', 'DEV', { expectedRecruitmentVersion: '3' })
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(http.get).mockResolvedValue({ data: { data: value } })
})
it.each([
  { expectedRecruitmentVersion: ['3', '3'] },
  { expectedRecruitmentVersion: '0' },
  { expectedRecruitmentVersion: '9007199254740992' },
  { expectedRecruitmentVersion: '3', userId: '2' },
  {},
  { expectedRecruitmentVersion: '3.0' },
])('rejects invalid query %j', (query) => expect(() => context('11', 'DEV', query)).toThrow())
it.each(['0', '-1', '9223372036854775808', 'x'])('rejects invalid team %s', (id) =>
  expect(() => context(id, 'DEV', { expectedRecruitmentVersion: '3' })).toThrow(),
)
it.each([
  { score: 100 },
  { memberVersions: [] },
  { status: 'RANKED' },
  { status: ['NEEDS_CONFIRMATION'] },
  { teamId: '12' },
  { recruitmentVersion: 4 },
  { ruleVersion: 'future' },
  { evaluatedAt: 'bad' },
  { message: null },
])('rejects malformed or expanded response %j', (fields) => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...value, ...fields } } })
  return expect(readPreview(input)).rejects.toMatchObject({ status: 502 })
})
it('sends only public version and returns allowlisted response', async () => {
  expect(await readPreview(input)).toEqual(value)
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/me/matches/teams/11/positions/DEV', {
    params: { expectedRecruitmentVersion: 3 },
  })
})

import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import {
  appealAccessApi as api,
  accessPolicy,
  accessNotice,
  projectAuthorization,
  projectTaskPage,
  projectTaskDetail,
} from './appeal-access-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
const id = 'a2700cb0-195d-42e8-869a-b47efc89e797',
  at = '2026-11-29T20:00:00.123456Z'
const task = { id, submittedAt: at, state: 'CLAIMED' }
const detail = {
  task,
  reason: '私有合成理由',
  scores: { completion: 1, communication: 2, punctuality: 3, collaboration: 4, responsibility: 5 },
  memberFacts: {
    policyVersion: 'P10_V1',
    sameTeamHistoryRecorded: true,
    minimumOverlapSatisfied: true,
  },
  notice: accessNotice,
}
beforeEach(() => vi.resetAllMocks())
it('projects only authorized fields at all nested levels', () => {
  expect(
    projectAuthorization({
      policyVersion: accessPolicy,
      allowReview: false,
      version: 0,
      email: 'private',
    }),
  ).toEqual({ policyVersion: accessPolicy, allowReview: false, version: 0 })
  const r = projectTaskDetail({
    ...detail,
    explanation: 'hidden',
    task: { ...task, ownerId: 'secret' },
    memberFacts: { ...detail.memberFacts, memberId: 'secret' },
    scores: { ...detail.scores, text: 'secret' },
  })
  expect(r).toEqual(detail)
  expect(JSON.stringify(r)).not.toContain('secret')
})
it.each([
  null,
  {},
  { policyVersion: accessPolicy, allowReview: 'true', version: 1 },
  { policyVersion: accessPolicy, allowReview: true, version: 0 },
  { policyVersion: accessPolicy, allowReview: false, version: -1 },
  { policyVersion: 'old', allowReview: false, version: 1 },
])('rejects invalid authorization %o', (v) => expect(() => projectAuthorization(v)).toThrow())
it.each([
  { ...detail, reason: '' },
  { ...detail, notice: 'other' },
  { ...detail, task: { ...task, state: 'UNCLAIMED' } },
  { ...detail, memberFacts: { ...detail.memberFacts, minimumOverlapSatisfied: false } },
  { ...detail, scores: { ...detail.scores, completion: 0 } },
  { ...detail, task: { ...task, submittedAt: '2026-02-30T00:00:00Z' } },
])('rejects incomplete review content', (v) => expect(() => projectTaskDetail(v)).toThrow())
it('validates pagination, direction, duplicates and fixed item state', () => {
  const p = { items: [task], total: 1, page: 1, size: 20 }
  expect(projectTaskPage(p, 'MINE', 1)).toEqual(p)
  for (const v of [
    { ...p, total: -1 },
    { ...p, size: 50 },
    { ...p, page: 2 },
    { ...p, items: [task, task], total: 2 },
  ])
    expect(() => projectTaskPage(v, 'MINE', 1)).toThrow()
  expect(() => projectTaskPage(p, 'UNCLAIMED', 1)).toThrow()
})
it('uses exact owner payload, key and current version', async () => {
  vi.mocked(http.post).mockResolvedValue({
    data: { data: { policyVersion: accessPolicy, allowReview: true, version: 2 } },
  })
  await api.save(
    '11',
    '2',
    { policyVersion: accessPolicy, allowReview: true, expectedVersion: 1, confirmed: true },
    'operation-key-123456',
  )
  expect(http.post).toHaveBeenCalledWith(
    '/me/teams/11/received-reviews/2/appeal/review-authorization',
    { policyVersion: accessPolicy, allowReview: true, expectedVersion: 1, confirmed: true },
    { headers: { 'Idempotency-Key': 'operation-key-123456' } },
  )
})
it('binds detail and claim receipts to the requested task', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: detail } })
  expect(await api.detail(id)).toEqual(detail)
  vi.mocked(http.post).mockResolvedValue({
    data: { data: { id, state: 'CLAIMED', claimedAt: at } },
  })
  expect((await api.claim(id, 'operation-key-123456')).id).toBe(id)
  vi.mocked(http.post).mockResolvedValue({
    data: { data: { id: '00000000-0000-0000-0000-000000000000', state: 'CLAIMED', claimedAt: at } },
  })
  await expect(api.claim(id, 'operation-key-123456')).rejects.toThrow()
})
it.each(['0', '01', '9223372036854775808', '1?actor=2'])(
  'rejects invalid owner ids %s before networking',
  async (bad) => {
    await expect(api.authorization(bad, '2')).rejects.toThrow()
    expect(http.get).not.toHaveBeenCalled()
  },
)
it('rejects forged inputs before networking', async () => {
  await expect(
    api.save(
      '1',
      '2',
      {
        policyVersion: accessPolicy,
        allowReview: true,
        expectedVersion: 0,
        confirmed: false as unknown as true,
      },
      'operation-key-123456',
    ),
  ).rejects.toThrow()
  await expect(api.claim(id, 'short')).rejects.toThrow()
  await expect(api.queue('MINE', 0)).rejects.toThrow()
  expect(http.post).not.toHaveBeenCalled()
  expect(http.get).not.toHaveBeenCalled()
})

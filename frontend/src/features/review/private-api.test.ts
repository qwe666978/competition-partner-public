import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import { privateApi, projectOwn, validText, type ReviewBody } from './private-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
const own = () => ({
  policyVersion: 'P10_V1',
  submittedAt: '2026-11-04T00:00:00.123456Z',
  scores: { completion: 1, communication: 2, punctuality: 3, collaboration: 4, responsibility: 5 },
  explanation: null,
})
it('projects own fields and strips other-direction metadata', () =>
  expect(projectOwn({ ...own(), oppositeSubmitted: true, actorId: 1 })).toEqual(own()))
it.each([
  { policyVersion: 'OTHER' },
  { submittedAt: 'invalid' },
  { scores: {} },
  { scores: { ...own().scores, completion: '3' } },
  { scores: { ...own().scores, completion: 3.5 } },
  { explanation: 123 },
])('rejects invalid own result %j', (change) =>
  expect(() => projectOwn({ ...own(), ...change })).toThrow(),
)
it('unicode limit counts code points and rejects lone surrogate', () => {
  expect(validText('😀'.repeat(1000))).toBe(true)
  expect(validText('字'.repeat(1001))).toBe(false)
  expect(validText('\ud800')).toBe(false)
})
it('posts whitelisted body and original key', async () => {
  vi.mocked(http.post).mockResolvedValue({
    data: { data: { submitted: true, policyVersion: 'P10_V1', submittedAt: own().submittedAt } },
  })
  const body: ReviewBody = {
    policyVersion: 'P10_V1',
    confirmed: true,
    scores: own().scores,
    explanation: null,
  }
  await privateApi.submit('11', '2', body, 'original-key')
  expect(http.post).toHaveBeenCalledWith('/me/teams/11/reviews/2', body, {
    headers: { 'Idempotency-Key': 'original-key' },
  })
})
it('invalid link never reaches network', async () => {
  await expect(privateApi.read('0', '2')).rejects.toThrow()
  expect(http.get).not.toHaveBeenCalled()
})
it.each([
  { confirmed: false },
  { policyVersion: 'OTHER' },
  { explanation: 123 },
  { explanation: '\ud800' },
  { scores: { ...own().scores, completion: 0 } },
  { scores: { ...own().scores, communication: '3' } },
])('invalid input fails with 400 before posting %j', async (change) => {
  const body = { ...own(), confirmed: true, ...change } as unknown as ReviewBody
  await expect(privateApi.submit('11', '2', body, 'original-key')).rejects.toMatchObject({
    status: 400,
  })
  expect(http.post).not.toHaveBeenCalled()
})
it('own read uses current direction and strips unapproved fields', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...own(), oppositeSubmitted: true } } })
  expect(await privateApi.read('9223372036854775807', '2')).toEqual(own())
  expect(http.get).toHaveBeenCalledWith('/me/teams/9223372036854775807/reviews/2')
})
it('malformed receipt remains an unconfirmed server result', async () => {
  vi.mocked(http.post).mockResolvedValue({
    data: { data: { submitted: true, policyVersion: 'P10_V1', submittedAt: 'invalid' } },
  })
  await expect(
    privateApi.submit(
      '11',
      '2',
      { ...own(), policyVersion: 'P10_V1', confirmed: true },
      'original-key',
    ),
  ).rejects.toMatchObject({ status: 502 })
})

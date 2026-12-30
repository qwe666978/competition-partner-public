import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import {
  appealApi,
  appealPolicy,
  appealWindowPolicy,
  projectAppealWindow,
  projectAppealReceipt,
  projectOwnAppeal,
  validAppealReason,
} from './appeal-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
const dates = {
  state: 'PERIOD_OPEN',
  policyVersion: appealWindowPolicy,
  firstDisplayedAt: '2026-11-01T00:00:00.906240517Z',
  closesAt: '2026-11-15T00:00:00.906240517Z',
  submissionAvailable: true,
}
const receipt = {
  id: '0c82f735-08f3-46b1-8000-e61c090e87ef',
  state: 'SUBMITTED',
  policyVersion: appealPolicy,
  submittedAt: '2026-11-02T01:00:00Z',
}
beforeEach(() => vi.resetAllMocks())
it('projects only authorized fields and exact nanosecond dates', () => {
  expect(projectAppealWindow({ ...dates, reason: 'private' })).toEqual(dates)
  expect(projectAppealReceipt({ ...receipt, reason: 'secret' })).toEqual(receipt)
  expect(projectOwnAppeal({ ...receipt, reason: '文字', authorEmail: 'private' })).toEqual({
    ...receipt,
    reason: '文字',
  })
})
it.each([
  { state: 'NOT_RECORDED', firstDisplayedAt: null, closesAt: null, submissionAvailable: false },
  { state: 'NOT_YET_OPEN', submissionAvailable: false },
  { state: 'PERIOD_CLOSED', submissionAvailable: false },
  { submissionAvailable: false },
])('accepts server window variant %o', (change) =>
  expect(projectAppealWindow({ ...dates, ...change })).toEqual({ ...dates, ...change }),
)
it.each([
  null,
  {},
  { ...dates, policyVersion: 'other' },
  { ...dates, state: 'UNKNOWN' },
  { ...dates, submissionAvailable: 'true' },
  { ...dates, state: 'PERIOD_CLOSED' },
  { ...dates, closesAt: '2026-11-15T00:00:00.123456788Z' },
  { ...dates, firstDisplayedAt: '2026-02-30T00:00:00Z' },
  { ...dates, state: 'NOT_RECORDED', submissionAvailable: false },
  { ...dates, firstDisplayedAt: null },
])('rejects incomplete or inconsistent date contracts %o', (v) =>
  expect(() => projectAppealWindow(v)).toThrow(),
)
it.each([
  {},
  { ...receipt, id: '1' },
  { ...receipt, state: 'APPROVED' },
  { ...receipt, submittedAt: 'invalid' },
  { ...receipt, policyVersion: 'x' },
])('rejects malformed receipt %o', (v) => expect(() => projectAppealReceipt(v)).toThrow())
it.each(['', ' \n\u3000', '\u001c', '😀'.repeat(2001), '\ud800', 'text\udc00'])(
  'rejects invalid reason',
  (v) => expect(validAppealReason(v)).toBe(false),
)
it('counts Unicode codepoints and preserves exact original text', () => {
  expect(validAppealReason('😀'.repeat(2000))).toBe(true)
  expect(validAppealReason(' 原文\n ')).toBe(true)
  expect(() => projectOwnAppeal({ ...receipt, reason: '' })).toThrow()
})
it('uses received direction and whitelists outgoing body', async () => {
  vi.mocked(http.get)
    .mockResolvedValueOnce({ data: { data: dates } })
    .mockResolvedValueOnce({ data: { data: { ...receipt, reason: '原文' } } })
  vi.mocked(http.post).mockResolvedValue({ data: { data: receipt } })
  await appealApi.window('9223372036854775807', '2')
  expect(http.get).toHaveBeenLastCalledWith(
    '/me/teams/9223372036854775807/received-reviews/2/appeal-window',
  )
  await appealApi.read('11', '2')
  expect(http.get).toHaveBeenLastCalledWith('/me/teams/11/received-reviews/2/appeal')
  const body = {
    policyVersion: appealPolicy,
    confirmed: true as const,
    reason: ' 原文\n ',
    actor: 'forged',
  }
  await expect(appealApi.submit('11', '2', body, 'test-key-12345678')).resolves.toEqual(receipt)
  expect(http.post).toHaveBeenCalledWith(
    '/me/teams/11/received-reviews/2/appeal',
    { policyVersion: appealPolicy, confirmed: true, reason: ' 原文\n ' },
    { headers: { 'Idempotency-Key': 'test-key-12345678' } },
  )
})
it.each(['0', '01', '-1', '1?actor=2', '9223372036854775808'])(
  'rejects invalid identifiers %s before networking',
  async (id) => {
    await expect(appealApi.window(id, '2')).rejects.toThrow()
    await expect(appealApi.read('1', id)).rejects.toThrow()
    expect(http.get).not.toHaveBeenCalled()
  },
)
it('rejects unconfirmed or invalid outgoing requests', async () => {
  await expect(
    appealApi.submit(
      '1',
      '2',
      { policyVersion: appealPolicy, confirmed: false as unknown as true, reason: '理由' },
      'test-key-12345678',
    ),
  ).rejects.toThrow()
  await expect(
    appealApi.submit(
      '1',
      '2',
      { policyVersion: appealPolicy, confirmed: true, reason: '理由' },
      'short',
    ),
  ).rejects.toThrow()
  expect(http.post).not.toHaveBeenCalled()
})

import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import {
  projectSettings,
  projectReceived,
  sharingApi,
  sharingPolicy,
  receivedNotice,
  type SharingBody,
} from './sharing-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
const settings = () => ({ policyVersion: sharingPolicy, allowScores: false, version: 0 })
const received = () => ({
  scores: { completion: 1, communication: 2, punctuality: 3, collaboration: 4, responsibility: 5 },
  notice: receivedNotice,
})
it('projects only settings and never infers hidden submission state', () => {
  expect(
    projectSettings({ ...settings(), explanation: 'hidden', oppositeSubmitted: true }),
  ).toEqual(settings())
})
it.each([
  { policyVersion: 'OTHER' },
  { allowScores: 'false' },
  { version: -1 },
  { version: 0.5 },
  { version: '1' },
  { version: Number.MAX_SAFE_INTEGER + 1 },
  { allowScores: true },
])('rejects unsafe settings %j', (change) =>
  expect(() => projectSettings({ ...settings(), ...change })).toThrow(),
)
it('received projection strips private text, names and submission metadata', () => {
  expect(
    projectReceived({
      ...received(),
      explanation: '<script>hidden</script>',
      authorName: 'private',
      oppositeSubmitted: true,
    }),
  ).toEqual(received())
})
it.each([
  { notice: 'unknown notice' },
  { scores: {} },
  { scores: { ...received().scores, completion: 0 } },
  { scores: { ...received().scores, completion: '3' } },
  { scores: { ...received().scores, completion: 3.5 } },
])('rejects incomplete or changed received contract %j', (change) =>
  expect(() => projectReceived({ ...received(), ...change })).toThrow(),
)
it('read paths keep exact long strings and direction', async () => {
  vi.mocked(http.get)
    .mockResolvedValueOnce({ data: { data: settings() } })
    .mockResolvedValueOnce({ data: { data: received() } })
  await sharingApi.settings('9223372036854775807', '2')
  await sharingApi.received('9223372036854775807', '2')
  expect(http.get).toHaveBeenNthCalledWith(
    1,
    '/me/teams/9223372036854775807/reviews/2/score-sharing',
  )
  expect(http.get).toHaveBeenNthCalledWith(2, '/me/teams/9223372036854775807/received-reviews/2')
})
it('save whitelists explicit choice, version and original key', async () => {
  vi.mocked(http.post).mockResolvedValue({
    data: { data: { ...settings(), allowScores: true, version: 1 } },
  })
  const body: SharingBody = {
    policyVersion: sharingPolicy,
    expectedVersion: 0,
    allowScores: true,
    confirmed: true,
  }
  await sharingApi.save('11', '2', { ...body, actorId: '999' } as SharingBody, 'original-key')
  expect(http.post).toHaveBeenCalledWith('/me/teams/11/reviews/2/score-sharing', body, {
    headers: { 'Idempotency-Key': 'original-key' },
  })
})
it.each([
  { expectedVersion: -1 },
  { expectedVersion: 0.5 },
  { expectedVersion: Number.MAX_SAFE_INTEGER },
  { allowScores: 'true' },
  { confirmed: false },
  { policyVersion: 'OTHER' },
])('bad write fails before network %j', async (change) => {
  const body = {
    policyVersion: sharingPolicy,
    expectedVersion: 0,
    allowScores: true,
    confirmed: true,
    ...change,
  } as unknown as SharingBody
  await expect(sharingApi.save('11', '2', body, 'original-key')).rejects.toMatchObject({
    status: 400,
  })
  expect(http.post).not.toHaveBeenCalled()
})
it.each([
  { allowScores: true, version: 2 },
  { allowScores: false, version: 1 },
])('receipt mismatch stays unconfirmed %j', async (result) => {
  vi.mocked(http.post).mockResolvedValue({ data: { data: { ...settings(), ...result } } })
  await expect(
    sharingApi.save(
      '11',
      '2',
      { policyVersion: sharingPolicy, expectedVersion: 0, allowScores: true, confirmed: true },
      'original-key',
    ),
  ).rejects.toMatchObject({ status: 502 })
})
it('invalid routes never reach server', async () => {
  await expect(sharingApi.settings('0', '2')).rejects.toThrow()
  await expect(sharingApi.received('11', '../other')).rejects.toThrow()
  expect(http.get).not.toHaveBeenCalled()
})

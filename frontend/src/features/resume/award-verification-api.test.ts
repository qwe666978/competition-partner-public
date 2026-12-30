import { beforeEach, it, expect, vi } from 'vitest'
import { http } from '../../api/http'
import {
  awardVerificationApi,
  projectAwardVerification,
  projectAwardVerificationSettings,
  awardVerificationStatement,
} from './award-verification-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
const a = '11111111-1111-4111-8111-111111111111'
const ready = () => ({
  version: 1,
  contentVersion: 2,
  state: 'READY',
  selections: [{ awardId: a, available: true }],
})
it('projects only the fixed per-award statement without private metadata', () =>
  expect(
    projectAwardVerification({
      sourceType: 'MATERIAL_REVIEW',
      statement: awardVerificationStatement,
      reviewerId: 'private',
      requestId: 'private',
    }),
  ).toEqual({ sourceType: 'MATERIAL_REVIEW', statement: awardVerificationStatement }))
it.each(['本版本所选材料经平台审核', '官方认证', null])(
  'rejects whole-experience or official statement %s',
  (statement) =>
    expect(() => projectAwardVerification({ sourceType: 'MATERIAL_REVIEW', statement })).toThrow(),
)
it.each([
  { version: -1 },
  { version: '1' },
  { contentVersion: null },
  { state: 'APPROVED' },
  { state: 'DISABLED' },
  { state: 'STALE' },
  { selections: [{ awardId: a, available: 'true' }] },
  {
    selections: [
      { awardId: a, available: true },
      { awardId: a, available: true },
    ],
  },
  { selections: [{ awardId: '1', available: true }] },
])('rejects malformed selection state %j', (change) =>
  expect(() => projectAwardVerificationSettings({ ...ready(), ...change })).toThrow(),
)
it('default empty and private selection metadata are projected independently', () => {
  expect(
    projectAwardVerificationSettings({
      version: 0,
      contentVersion: null,
      state: 'DISABLED',
      selections: [],
    }).selections,
  ).toEqual([])
  expect(
    projectAwardVerificationSettings({
      ...ready(),
      selections: [{ awardId: a, available: true, requestId: 'private' }],
    }).selections,
  ).toEqual([{ awardId: a, available: true }])
})
it('sends exact full replacement, consent and operation key, rejects incomplete receipts', async () => {
  const input = {
    expectedVersion: 0,
    expectedContentVersion: 2,
    awardIds: [a],
    policyVersion: 'AWARD_VERIFICATION_V1' as const,
    consentAccepted: true,
  }
  const r = { version: 1, contentVersion: 2, selectedCount: 1, recordedAt: '2026-11-28T00:00:00Z' }
  vi.mocked(http.post).mockResolvedValue({ data: { data: r } })
  await awardVerificationApi.save('id', input, 'original-key')
  expect(http.post).toHaveBeenCalledWith('/me/experiences/id/award-verification-settings', input, {
    headers: { 'Idempotency-Key': 'original-key' },
  })
  vi.mocked(http.post).mockResolvedValue({ data: { data: { ...r, selectedCount: 0 } } })
  await expect(awardVerificationApi.save('id', input, 'original-key')).rejects.toThrow()
})

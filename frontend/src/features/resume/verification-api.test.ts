import { beforeEach, it, expect, vi } from 'vitest'
import { http } from '../../api/http'
import {
  verificationApi,
  projectVerification,
  projectVerificationSettings,
  verificationStatement,
} from './verification-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
const ready = () => ({
  version: 1,
  contentVersion: 2,
  enabled: true,
  state: 'READY',
  verification: { sourceType: 'MATERIAL_REVIEW', statement: verificationStatement },
})
it('projects exactly the fixed statement and type without private review data', () => {
  expect(
    projectVerification({
      ...ready().verification,
      note: 'private',
      reviewerId: 1,
      requestId: 'secret',
      reviewedAt: 'private',
    }),
  ).toEqual(ready().verification)
})
it.each([
  { sourceType: 'ORGANIZER_CONFIRM' },
  { statement: '所有自述均真实' },
  { statement: null },
])('refuses invalid verification claims %j', (change) =>
  expect(() => projectVerification({ ...ready().verification, ...change })).toThrow(),
)
it.each([
  { version: -1 },
  { version: '1' },
  { contentVersion: null },
  { enabled: 'true' },
  { state: 'APPROVED' },
  { state: 'DISABLED' },
  { verification: null },
])('rejects inconsistent settings %j', (change) =>
  expect(() => projectVerificationSettings({ ...ready(), ...change })).toThrow(),
)
it('default off exposes no inferred approval', () =>
  expect(
    projectVerificationSettings({
      version: 0,
      contentVersion: null,
      enabled: false,
      state: 'DISABLED',
      verification: null,
    }).verification,
  ).toBeNull())
it('requires exact save receipt and preserves independent consent and operation key', async () => {
  const input = {
    expectedVersion: 0,
    expectedContentVersion: 2,
    enabled: true,
    policyVersion: 'RESUME_VERIFICATION_V1' as const,
    consentAccepted: true,
  }
  const receipt = {
    version: 1,
    contentVersion: 2,
    enabled: true,
    recordedAt: '2026-11-28T00:00:00Z',
  }
  vi.mocked(http.post).mockResolvedValue({ data: { data: receipt } })
  await verificationApi.save('id', input, 'original-key')
  expect(http.post).toHaveBeenCalledWith('/me/experiences/id/verification-settings', input, {
    headers: { 'Idempotency-Key': 'original-key' },
  })
  vi.mocked(http.post).mockResolvedValue({ data: { data: { ...receipt, version: 2 } } })
  await expect(verificationApi.save('id', input, 'original-key')).rejects.toThrow()
})

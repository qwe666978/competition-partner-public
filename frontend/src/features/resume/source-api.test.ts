import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import { sourceApi, projectSource, projectSourceSettings } from './source-api'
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
  source: { sourceType: 'SITE_MEMBERSHIP', competitionTitle: '合成赛事' },
})
it.each(['SITE_MEMBERSHIP', 'USER_CLAIM'])(
  'projects only authorized %s source fields',
  (sourceType) => {
    expect(
      projectSource({
        sourceType,
        competitionTitle: '合成赛事',
        teamName: 'private',
        membershipId: 1,
      }),
    ).toEqual({ sourceType, competitionTitle: '合成赛事' })
  },
)
it.each([
  { sourceType: 'OFFICIAL' },
  { competitionTitle: '' },
  { source: null },
  { state: 'DISABLED' },
  { version: -1 },
  { enabled: 'true' },
  { contentVersion: null },
])('rejects inconsistent source %j', (change) => {
  const value: Record<string, unknown> = { ...ready(), ...change }
  if ('sourceType' in change || 'competitionTitle' in change)
    value.source = { ...ready().source, ...change }
  expect(() => projectSourceSettings(value)).toThrow()
})
it('default off requires no implicit source', () => {
  expect(
    projectSourceSettings({
      version: 0,
      contentVersion: null,
      enabled: false,
      state: 'DISABLED',
      source: null,
    }).source,
  ).toBeNull()
})
it('sends exact independent consent and original operation key', async () => {
  const input = {
    expectedVersion: 0,
    expectedContentVersion: 2,
    enabled: true,
    policyVersion: 'RESUME_SOURCE_V1' as const,
    consentAccepted: true,
  }
  vi.mocked(http.post).mockResolvedValue({
    data: {
      data: { version: 1, contentVersion: 2, enabled: true, recordedAt: '2026-11-27T00:00:00Z' },
    },
  })
  await sourceApi.save('id', input, 'original-key')
  expect(http.post).toHaveBeenCalledWith('/me/experiences/id/source-settings', input, {
    headers: { 'Idempotency-Key': 'original-key' },
  })
  vi.mocked(http.post).mockResolvedValue({
    data: {
      data: { version: 2, contentVersion: 2, enabled: true, recordedAt: '2026-11-27T00:00:00Z' },
    },
  })
  await expect(sourceApi.save('id', input, 'original-key')).rejects.toThrow()
})

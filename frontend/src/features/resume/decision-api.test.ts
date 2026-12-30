import { beforeEach, it, expect, vi } from 'vitest'
import { http } from '../../api/http'
import { projectConclusion, submitEvidenceDecision, validDecisionNote } from './decision-api'
import { reviewApi } from './review-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
const id = '11111111-1111-4111-8111-111111111111',
  r = '22222222-2222-4222-8222-222222222222',
  f = '33333333-3333-4333-8333-333333333333',
  at = '2026-11-26T00:00:00Z'
const conclusion = {
  decision: 'APPROVED',
  note: '仅所选版材料',
  sourceType: 'MATERIAL_REVIEW',
  reviewedAt: at,
}
const row = {
  id: r,
  experienceId: id,
  contentVersion: 2,
  awardId: null,
  status: 'APPROVED',
  requestVersion: 3,
  policyVersion: 'EVIDENCE_REVIEW_V1',
  consentedAt: at,
  withdrawnAt: null,
}
const file = { fileId: f, mediaType: 'image/png', byteSize: 3, createdAt: at }
const response = (data: unknown) => ({ data: { data } })
beforeEach(() => vi.resetAllMocks())

it.each(['APPROVED', 'REJECTED'])(
  'projects %s conclusion without reviewer identity or extra fields',
  async (status) => {
    const value = { ...conclusion, decision: status }
    vi.mocked(http.get).mockResolvedValue(
      response({
        request: { ...row, status },
        files: [file],
        conclusion: { ...value, reviewerId: 'private', diskPath: 'private' },
      }),
    )
    expect((await reviewApi.detail(id, 2, r)).conclusion).toEqual(value)
  },
)
it.each(['PENDING', 'WITHDRAWN'])(
  'requires null conclusion for %s and accepts the current V55 contract',
  async (status) => {
    const request = { ...row, status, withdrawnAt: status === 'WITHDRAWN' ? at : null }
    vi.mocked(http.get).mockResolvedValue(response({ request, files: [file], conclusion: null }))
    expect((await reviewApi.detail(id, 2, r)).conclusion).toBeNull()
    vi.mocked(http.get).mockResolvedValue(response({ request, files: [file], conclusion }))
    await expect(reviewApi.detail(id, 2, r)).rejects.toThrow()
  },
)
it.each(['missing', 'decision', 'source', 'note', 'time', 'withdrawal', 'version'])(
  'rejects incompatible %s final owner detail',
  async (defect) => {
    const value = { ...conclusion },
      request = { ...row }
    if (defect === 'decision') value.decision = 'REJECTED'
    if (defect === 'source') value.sourceType = 'ORGANIZER_CONFIRM'
    if (defect === 'note') value.note = '字'.repeat(1001)
    if (defect === 'time') value.reviewedAt = 'bad'
    if (defect === 'withdrawal') Object.assign(request, { withdrawnAt: at })
    if (defect === 'version') request.requestVersion = 2
    vi.mocked(http.get).mockResolvedValue(
      response({ request, files: [file], conclusion: defect === 'missing' ? undefined : value }),
    )
    await expect(reviewApi.detail(id, 2, r)).rejects.toThrow()
  },
)
it('does not invent a conclusion for an unrecognized state', () => {
  expect(() => projectConclusion(conclusion, 'ORGANIZER_CONFIRM')).toThrow()
})
it('accepts Unicode code points and rejects blank overlong or control text', () => {
  expect(validDecisionNote(' 📚'.repeat(500))).toBe(true)
  expect(validDecisionNote('📚'.repeat(1000))).toBe(true)
  for (const text of [
    ' \t\n',
    '字'.repeat(1001),
    '📚'.repeat(1001),
    '坏\u0000字符',
    '坏\u0085字符',
  ])
    expect(validDecisionNote(text)).toBe(false)
})
it('sends only the explicit decision, note and request version with the original key', async () => {
  const input = { expectedRequestVersion: 4, decision: 'REJECTED' as const, note: '材料不足' }
  vi.mocked(http.post).mockResolvedValue(
    response({ requestId: r, requestVersion: 5, status: 'REJECTED', recordedAt: at }),
  )
  expect(await submitEvidenceDecision(r, input, 'original-key')).toEqual({
    requestId: r,
    requestVersion: 5,
    status: 'REJECTED',
  })
  expect(http.post).toHaveBeenCalledWith(`/admin/evidence-review-tasks/${r}/decision`, input, {
    headers: { 'Idempotency-Key': 'original-key' },
  })
})
it.each(['id', 'version', 'decision', 'time'])(
  'rejects mismatched %s decision receipt as unknown result',
  async (defect) => {
    vi.mocked(http.post).mockResolvedValue(
      response({
        requestId: defect === 'id' ? f : r,
        requestVersion: defect === 'version' ? 2 : 3,
        status: defect === 'decision' ? 'REJECTED' : 'APPROVED',
        recordedAt: defect === 'time' ? 'bad' : at,
      }),
    )
    await expect(
      submitEvidenceDecision(
        r,
        { expectedRequestVersion: 2, decision: 'APPROVED', note: '说明' },
        'key',
      ),
    ).rejects.toMatchObject({ status: 502 })
  },
)

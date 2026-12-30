import { beforeEach, it, expect, vi } from 'vitest'
import { http } from '../../api/http'
import { reviewApi } from './review-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
const id = '11111111-1111-4111-8111-111111111111',
  r = '22222222-2222-4222-8222-222222222222',
  f = '33333333-3333-4333-8333-333333333333',
  at = '2026-11-26T00:00:00Z'
const row = {
  id: r,
  experienceId: id,
  contentVersion: 2,
  awardId: null,
  status: 'PENDING',
  requestVersion: 1,
  policyVersion: 'EVIDENCE_REVIEW_V1',
  consentedAt: at,
  withdrawnAt: null,
}
const task = {
  id: r,
  contentVersion: 2,
  targetKind: 'EXPERIENCE',
  requestVersion: 2,
  consentedAt: at,
  claimed: true,
}
const file = { fileId: f, mediaType: 'image/png', byteSize: 3, createdAt: at }
const response = (data: unknown) => ({ data: { data } })
beforeEach(() => vi.resetAllMocks())
it('projects owner page and strips extra root and row fields', async () => {
  vi.mocked(http.get).mockResolvedValue(
    response({
      items: [{ ...row, secret: 'private' }],
      page: 1,
      size: 20,
      total: 1,
      secret: 'private',
    }),
  )
  expect(await reviewApi.list(id, 2)).toEqual({ items: [row], page: 1, size: 20, total: 1 })
})
it.each(['owner', 'version', 'state', 'duplicates', 'size'])(
  'rejects owner %s contract',
  async (defect) => {
    let items = [row]
    if (defect === 'owner') items = [{ ...row, experienceId: r }]
    if (defect === 'version') items = [{ ...row, contentVersion: 3 }]
    if (defect === 'state') items = [{ ...row, status: 'APPROVED' }]
    if (defect === 'duplicates') items = [row, row]
    vi.mocked(http.get).mockResolvedValue(
      response({ items, page: 1, size: defect === 'size' ? 50 : 20, total: items.length }),
    )
    await expect(reviewApi.list(id, 2)).rejects.toThrow()
  },
)
it('submit sends only explicit policy consent and canonical chosen file ids', async () => {
  const body = {
    awardId: null,
    policyVersion: 'EVIDENCE_REVIEW_V1' as const,
    fileIds: [f],
    consentAccepted: true as const,
  }
  vi.mocked(http.post).mockResolvedValue(
    response({ requestId: r, requestVersion: 1, status: 'PENDING', recordedAt: at }),
  )
  expect((await reviewApi.submit(id, 2, body, 'key')).requestId).toBe(r)
  expect(http.post).toHaveBeenCalledWith(
    `/me/experiences/${id}/revisions/2/evidence-reviews`,
    body,
    { headers: { 'Idempotency-Key': 'key' } },
  )
})
it.each(['target', 'version', 'state'])('rejects wrong %s withdraw receipt', async (defect) => {
  vi.mocked(http.post).mockResolvedValue(
    response({
      requestId: defect === 'target' ? f : r,
      requestVersion: defect === 'version' ? 1 : 3,
      status: defect === 'state' ? 'PENDING' : 'WITHDRAWN',
      recordedAt: at,
    }),
  )
  await expect(reviewApi.withdraw(id, 2, r, 2, 'key')).rejects.toThrow()
})
it('withdraw sends request version rather than content version', async () => {
  vi.mocked(http.post).mockResolvedValue(
    response({ requestId: r, requestVersion: 4, status: 'WITHDRAWN', recordedAt: at }),
  )
  await reviewApi.withdraw(id, 2, r, 3, 'key')
  expect(http.post).toHaveBeenCalledWith(
    expect.stringContaining(r + '/withdraw'),
    { expectedRequestVersion: 3 },
    { headers: { 'Idempotency-Key': 'key' } },
  )
})
it('queue projection excludes extra private fields', async () => {
  vi.mocked(http.get).mockResolvedValue(
    response({ items: [{ ...task, title: 'secret' }], page: 1, size: 20, total: 1 }),
  )
  expect((await reviewApi.queue('MINE')).items).toEqual([task])
  await expect(reviewApi.queue('UNCLAIMED')).rejects.toThrow()
})
it('claim checks receipt advances the request version', async () => {
  vi.mocked(http.post).mockResolvedValue(
    response({ requestId: r, requestVersion: 2, claimedAt: at }),
  )
  await reviewApi.claim(r, 1, 'key')
  await expect(reviewApi.claim(r, 2, 'key')).rejects.toThrow()
})
it('award detail rejects private role and results rather than displaying excess data', async () => {
  vi.mocked(http.get).mockResolvedValue(
    response({
      task: { ...task, targetKind: 'AWARD' },
      content: {
        title: '自述',
        categoryCode: 'TECHNOLOGY',
        roleText: 'secret',
        resultText: null,
        startDate: null,
        endDate: null,
      },
      award: {
        awardId: f,
        name: '合成',
        levelText: '',
        awardedOn: null,
        sourceType: 'USER_CLAIM',
        createdAt: at,
      },
      files: [file],
    }),
  )
  await expect(reviewApi.task(r)).rejects.toThrow()
})
it('detail projects necessary fields and no owner contact', async () => {
  vi.mocked(http.get).mockResolvedValue(
    response({
      task,
      content: {
        title: '自述',
        categoryCode: 'TECHNOLOGY',
        roleText: '',
        resultText: '',
        startDate: null,
        endDate: null,
        email: 'secret',
      },
      award: null,
      files: [{ ...file, path: 'secret' }],
    }),
  )
  const value = await reviewApi.task(r)
  expect(JSON.stringify(value)).not.toContain('secret')
})
it.each(['file', 'type', 'header'])('download rejects %s mismatch', async (defect) => {
  vi.mocked(http.get).mockResolvedValue({
    data: new Blob([defect === 'file' ? 'badfile' : 'abc'], {
      type: defect === 'type' ? 'text/html' : 'image/png',
    }),
    headers: {
      'x-content-type-options': 'nosniff',
      'content-disposition': defect === 'header' ? 'inline' : 'attachment;',
    },
  })
  await expect(
    reviewApi.download(r, file as Parameters<typeof reviewApi.download>[1]),
  ).rejects.toThrow()
})

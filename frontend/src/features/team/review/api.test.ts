import { afterEach, it, expect, vi } from 'vitest'
import { http } from '../../../api/http'
import { recruitmentReviewApi } from './api'
afterEach(() => vi.restoreAllMocks())
it('approval sends only manual declarations, review version and reason with the request key', async () => {
  const post = vi.spyOn(http, 'post').mockResolvedValue({ data: { data: { state: 'APPROVED' } } })
  const body = {
    expectedVersion: 2,
    reason: '人工审查演示',
    checks: {
      sourceChecked: true,
      eligibilityChecked: true,
      positionsChecked: true,
      contentSafetyChecked: true,
    },
  }
  await recruitmentReviewApi.approve('71/x', body, 'approval-key')
  expect(post).toHaveBeenCalledWith('/admin/team-recruitment-submissions/71%2Fx/approve', body, {
    headers: { 'Idempotency-Key': 'approval-key' },
  })
})
it('readiness is a numeric object GET without query, role or approval token', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: {} } })
  await recruitmentReviewApi.readiness('71/x')
  expect(get).toHaveBeenCalledWith('/admin/team-recruitment-submissions/71%2Fx/readiness')
})
it('rejection carries review version and reason with encoded target and key', async () => {
  const post = vi
    .spyOn(http, 'post')
    .mockResolvedValue({ data: { data: { id: '71', state: 'REJECTED' } } })
  const body = { expectedVersion: 2, reason: '补充说明' }
  await recruitmentReviewApi.reject('71/x', body, 'test-key')
  expect(post).toHaveBeenCalledWith('/admin/team-recruitment-submissions/71%2Fx/reject', body, {
    headers: { 'Idempotency-Key': 'test-key' },
  })
})
it('queue sends only bounded pagination', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: { items: [] } } })
  await recruitmentReviewApi.queue(2)
  expect(get).toHaveBeenCalledWith('/admin/team-recruitment-submissions', {
    params: { page: 2, size: 20 },
  })
})
it('claim encodes target and carries review version and original key', async () => {
  const post = vi.spyOn(http, 'post').mockResolvedValue({ data: { data: {} } })
  const body = { expectedVersion: 1 }
  await recruitmentReviewApi.claim('71/x', body, 'test-key')
  expect(post).toHaveBeenCalledWith('/admin/team-recruitment-submissions/71%2Fx/claim', body, {
    headers: { 'Idempotency-Key': 'test-key' },
  })
})
it('detail uses staff path without a client role or owner identity', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: {} } })
  await recruitmentReviewApi.detail('71/x')
  expect(get).toHaveBeenCalledWith('/admin/team-recruitment-submissions/71%2Fx')
})

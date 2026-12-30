import { expect, it, vi, beforeEach } from 'vitest'
import { http } from '../../../api/http'
import { applicationApi } from './api'
vi.mock('../../../api/http', () => ({ http: { get: vi.fn(), post: vi.fn() } }))
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(http.get).mockResolvedValue({ data: { data: { id: '51' } } })
  vi.mocked(http.post).mockResolvedValue({ data: { data: { id: '51' } } })
})
it('submits only the selected intent and key to an encoded target', async () => {
  const body = {
    expectedRecruitmentVersion: 3,
    positionCode: 'DESIGN',
    message: '演示',
    eligibilityAcknowledged: true,
  }
  await applicationApi.submit('a/b', body, 'request-key')
  expect(http.post).toHaveBeenCalledWith('/teams/a%2Fb/applications', body, {
    headers: { 'Idempotency-Key': 'request-key' },
  })
})
it('reads only the current session application collection and detail', async () => {
  await applicationApi.list(2)
  await applicationApi.detail('a/b')
  expect(http.get).toHaveBeenNthCalledWith(1, '/me/team-applications', {
    params: { page: 2, size: 20 },
  })
  expect(http.get).toHaveBeenNthCalledWith(2, '/me/team-applications/a%2Fb')
})
it('withdraws with a version and preserved key', async () => {
  const body = { expectedVersion: 1, reason: '时间变化' }
  expect(await applicationApi.withdraw('51', body, 'same-key')).toEqual({ id: '51' })
  expect(http.post).toHaveBeenCalledWith('/me/team-applications/51/withdraw', body, {
    headers: { 'Idempotency-Key': 'same-key' },
  })
})
it('sends only supported session-scoped filter and pagination fields', async () => {
  await applicationApi.list(3, 'OVERDUE')
  expect(http.get).toHaveBeenCalledWith('/me/team-applications', {
    params: { page: 3, size: 20, status: 'OVERDUE' },
  })
})

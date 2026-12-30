import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { captainApplicationApi } from './captainApi'
vi.mock('../../../api/http', () => ({ http: { get: vi.fn(), post: vi.fn() } }))
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(http.get).mockResolvedValue({ data: { data: { items: [] } } })
})
it('uses the session captain path and real pagination, without a user or role parameter', async () => {
  await captainApplicationApi.list('a/b', 2)
  expect(http.get).toHaveBeenCalledWith('/me/teams/a%2Fb/applications', {
    params: { page: 2, size: 20 },
  })
})
it('encodes both team and request in the detail path', async () => {
  expect(await captainApplicationApi.detail('a/b', 'x/y')).toEqual({ items: [] })
  expect(http.get).toHaveBeenCalledWith('/me/teams/a%2Fb/applications/x%2Fy')
})
it('filters the encoded current team without any operator or role field', async () => {
  await captainApplicationApi.list('a/b', 3, 'OVERDUE')
  expect(http.get).toHaveBeenCalledWith('/me/teams/a%2Fb/applications', {
    params: { page: 3, size: 20, status: 'OVERDUE' },
  })
})

it('rejects with version, reason and idempotency key on an encoded scoped path', async () => {
  vi.mocked(http.post).mockResolvedValue({ data: { data: { id: '51' } } })
  const body = { expectedVersion: 1, reason: '岗位安排' }
  await captainApplicationApi.reject('a/b', 'x/y', body, 'same-key')
  expect(http.post).toHaveBeenCalledWith('/me/teams/a%2Fb/applications/x%2Fy/reject', body, {
    headers: { 'Idempotency-Key': 'same-key' },
  })
})

it('approves a scoped request with the current version and qualification acknowledgment', async () => {
  vi.mocked(http.post).mockResolvedValue({ data: { data: { state: 'ACCEPTED' } } })
  const body = { expectedVersion: 1, reason: '核对说明', eligibilityAcknowledged: true }
  await captainApplicationApi.approve('a/b', 'x/y', body, 'same-key')
  expect(http.post).toHaveBeenCalledWith('/me/teams/a%2Fb/applications/x%2Fy/approve', body, {
    headers: { 'Idempotency-Key': 'same-key' },
  })
})

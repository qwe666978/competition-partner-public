import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { membershipApi } from './api'
vi.mock('../../../api/http', () => ({ http: { get: vi.fn(), post: vi.fn() } }))
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(http.get).mockResolvedValue({ data: { data: {} } })
  vi.mocked(http.post).mockResolvedValue({ data: { data: {} } })
})
it('reads session history and roster with bounded pagination', async () => {
  await membershipApi.list(2)
  expect(http.get).toHaveBeenCalledWith('/me/team-memberships', { params: { page: 2, size: 20 } })
  await membershipApi.roster('a/b', 3)
  expect(http.get).toHaveBeenCalledWith('/me/teams/a%2Fb/members', {
    params: { page: 3, size: 20 },
  })
})
it('encodes the historical membership id for detail and leave', async () => {
  await membershipApi.detail('a/b')
  expect(http.get).toHaveBeenCalledWith('/me/team-memberships/a%2Fb')
  const body = { expectedTeamVersion: 5, reasonCode: 'OTHER' as const }
  await membershipApi.leave('a/b', body, 'same-key')
  expect(http.post).toHaveBeenCalledWith('/me/team-memberships/a%2Fb/leave', body, {
    headers: { 'Idempotency-Key': 'same-key' },
  })
})

it('removes the encoded historical member with version reason and idempotency key', async () => {
  const body = { expectedTeamVersion: 5, reason: '合作安排调整' }
  await membershipApi.remove('a/b', 'x/y', body, 'same-key')
  expect(http.post).toHaveBeenCalledWith('/me/teams/a%2Fb/memberships/x%2Fy/remove', body, {
    headers: { 'Idempotency-Key': 'same-key' },
  })
})

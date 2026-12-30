import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { transferApi, transferLabel } from './api'
vi.mock('../../../api/http', () => ({ http: { get: vi.fn(), post: vi.fn() } }))
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(http.get).mockResolvedValue({ data: { data: {} } })
  vi.mocked(http.post).mockResolvedValue({ data: { data: {} } })
})
it('reads session participants with bounded page and encodes id', async () => {
  await transferApi.list(2)
  expect(http.get).toHaveBeenCalledWith('/me/captain-transfers', { params: { page: 2, size: 20 } })
  await transferApi.detail('a/b')
  expect(http.get).toHaveBeenCalledWith('/me/captain-transfers/a%2Fb')
})
it('creates a bound intent without actor identity', async () => {
  const body = { expectedTeamVersion: 9, targetMembershipId: '52', message: '交接' }
  await transferApi.create('a/b', body, 'key')
  expect(http.post).toHaveBeenCalledWith('/me/teams/a%2Fb/captain-transfers', body, {
    headers: { 'Idempotency-Key': 'key' },
  })
})
it.each(['accept', 'reject', 'withdraw'] as const)(
  'encodes %s with same key and exact caller body',
  async (action) => {
    const body = {
      expectedVersion: 1,
      reason: '测试',
      ...(action === 'accept' ? { expectedTeamVersion: 9, confirmed: true } : {}),
    }
    await transferApi.respond('a/b', action, body, 'key')
    expect(http.post).toHaveBeenCalledWith(`/me/captain-transfers/a%2Fb/${action}`, body, {
      headers: { 'Idempotency-Key': 'key' },
    })
  },
)
it('does not invent unknown transfer status', () => {
  expect(transferLabel('unexpected')).toBe('状态待确认')
})

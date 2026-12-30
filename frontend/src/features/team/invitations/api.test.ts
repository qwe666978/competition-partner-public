import { beforeEach, it, expect, vi } from 'vitest'
import { http } from '../../../api/http'
import { invitationApi } from './api'
it('forwards direction and omits default filters', async () => {
  await invitationApi.list(2, 'PENDING', 'MANAGED')
  expect(http.get).toHaveBeenLastCalledWith('/me/team-invitations', {
    params: { page: 2, size: 20, status: 'PENDING', direction: 'MANAGED' },
  })
  await invitationApi.list(1, 'ALL', 'ALL')
  expect(http.get).toHaveBeenLastCalledWith('/me/team-invitations', {
    params: { page: 1, size: 20 },
  })
})
vi.mock('../../../api/http', () => ({ http: { get: vi.fn(), post: vi.fn(), put: vi.fn() } }))
beforeEach(() => {
  vi.resetAllMocks()
  for (const fn of [http.get, http.post, http.put])
    vi.mocked(fn).mockResolvedValue({ data: { data: {} } })
})
it('reads and saves only session invitation settings with CAS', async () => {
  await invitationApi.settings()
  expect(http.get).toHaveBeenCalledWith('/me/invitation-settings')
  const b = { expectedVersion: 0, enabled: true }
  await invitationApi.saveSettings(b)
  expect(http.put).toHaveBeenCalledWith('/me/invitation-settings', b)
})
it('bounded list and encoded detail', async () => {
  await invitationApi.list(2)
  expect(http.get).toHaveBeenCalledWith('/me/team-invitations', { params: { page: 2, size: 20 } })
  await invitationApi.detail('a/b')
  expect(http.get).toHaveBeenCalledWith('/me/team-invitations/a%2Fb')
})
it('adds only the selected status to the session-scoped invitation query', async () => {
  await invitationApi.list(2, 'OVERDUE')
  expect(http.get).toHaveBeenCalledWith('/me/team-invitations', {
    params: { page: 2, size: 20, status: 'OVERDUE' },
  })
})
it('creates encoded target team without actor role', async () => {
  const b = {
    targetUserId: '2',
    expectedRecruitmentVersion: 3,
    positionCode: 'DEV',
    message: '合成演示',
    eligibilityAcknowledged: true,
  }
  await invitationApi.create('a/b', b, 'key')
  expect(http.post).toHaveBeenCalledWith('/me/teams/a%2Fb/invitations', b, {
    headers: { 'Idempotency-Key': 'key' },
  })
})
it.each(['accept', 'reject', 'withdraw'] as const)(
  'encodes %s and preserves exact body/key',
  async (action) => {
    const b = {
      expectedVersion: 1,
      reason: '回应',
      ...(action === 'accept'
        ? { expectedRecruitmentVersion: 3, eligibilityAcknowledged: true, confirmed: true }
        : {}),
    }
    await invitationApi.respond('a/b', action, b, 'key')
    expect(http.post).toHaveBeenCalledWith(`/me/team-invitations/a%2Fb/${action}`, b, {
      headers: { 'Idempotency-Key': 'key' },
    })
  },
)

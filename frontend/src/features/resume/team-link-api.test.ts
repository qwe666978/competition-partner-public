import { beforeEach, it, expect, vi } from 'vitest'
import { http } from '../../api/http'
import { teamLinkApi } from './team-link-api'
import { experienceApi } from './api'
import { item } from './testFixtures'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
vi.mock('./api', () => ({ experienceApi: { detail: vi.fn() } }))
const candidate = {
  membershipId: '33',
  teamId: '11',
  scopeId: '22',
  competitionRevisionId: '44',
  competitionTitle: '合成来源（非真实）',
  categoryCode: 'TECHNOLOGY',
  joinedAt: '2026-01-01T00:00:00Z',
  leftAtSnapshot: null,
}
const association = {
  ...candidate,
  linkedAt: '2026-02-01T00:00:00Z',
  sourceType: 'SITE_MEMBERSHIP',
}
beforeEach(() => vi.resetAllMocks())
it('projects current association without unrequested private fields', async () => {
  vi.mocked(http.get).mockResolvedValue({
    data: {
      data: {
        experienceId: item.id,
        version: 2,
        association: { ...association, teamName: 'private' },
      },
    },
  })
  expect((await teamLinkApi.read(item.id)).association).not.toHaveProperty('teamName')
})
it.each([
  { sourceType: 'OFFICIAL' },
  { membershipId: '9223372036854775808' },
  { leftAtSnapshot: '2025-01-01T00:00:00Z' },
  { linkedAt: 'bad' },
])('rejects unsafe association %j', async (change) => {
  vi.mocked(http.get).mockResolvedValue({
    data: {
      data: { experienceId: item.id, version: 2, association: { ...association, ...change } },
    },
  })
  await expect(teamLinkApi.read(item.id)).rejects.toThrow()
})
it('historical reader requires exact requested version', async () => {
  vi.mocked(http.get).mockResolvedValue({
    data: { data: { experienceId: item.id, version: 2, association: null } },
  })
  await expect(teamLinkApi.read(item.id, 1)).rejects.toThrow()
})
it('rejects duplicate candidate membership identifiers', async () => {
  vi.mocked(http.get).mockResolvedValue({
    data: { data: { items: [candidate, candidate], total: 2, page: 1, size: 20 } },
  })
  await expect(teamLinkApi.candidates(item.id)).rejects.toThrow()
})
it('inconsistent separately-read content and association versions block context', async () => {
  vi.mocked(experienceApi.detail).mockResolvedValue(item)
  vi.mocked(http.get)
    .mockResolvedValueOnce({
      data: { data: { experienceId: item.id, version: 2, association: null } },
    })
    .mockResolvedValueOnce({ data: { data: { items: [candidate], total: 1, page: 1, size: 20 } } })
  await expect(teamLinkApi.context(item.id)).rejects.toThrow()
})
it('checks command receipt version and membership', async () => {
  const body = { expectedVersion: 1, action: 'LINK' as const, membershipId: '33' }
  vi.mocked(http.post).mockResolvedValue({
    data: { data: { experienceId: item.id, version: 2, association } },
  })
  expect((await teamLinkApi.change(item.id, body, 'same-key')).version).toBe(2)
  expect(http.post).toHaveBeenCalledWith(`/me/experiences/${item.id}/team-link`, body, {
    headers: { 'Idempotency-Key': 'same-key' },
  })
  await expect(
    teamLinkApi.change(item.id, { ...body, action: 'UNLINK', membershipId: null }, 'same-key'),
  ).rejects.toThrow()
})

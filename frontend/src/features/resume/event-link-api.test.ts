import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import { experienceApi } from './api'
import { eventLinkApi } from './event-link-api'
import { teamLinkApi } from './team-link-api'
import { item } from './testFixtures'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
vi.mock('./api', () => ({ experienceApi: { detail: vi.fn() } }))
const candidate = {
  scopeId: '22',
  competitionRevisionId: '44',
  competitionTitle: '合成来源（非真实）',
  categoryCode: 'TECHNOLOGY',
  editionName: '合成届次',
  scopeName: null,
}
const association = {
  ...candidate,
  linkedAt: '2026-11-22T00:00:00Z',
  referenceType: 'USER_EVENT_REFERENCE',
}
const teamAssociation = {
  membershipId: '33',
  teamId: '11',
  scopeId: '22',
  competitionRevisionId: '44',
  competitionTitle: '合成',
  categoryCode: 'TECHNOLOGY',
  joinedAt: '2026-01-01T00:00:00Z',
  leftAtSnapshot: null,
  linkedAt: '2026-02-01T00:00:00Z',
  sourceType: 'SITE_MEMBERSHIP',
}
const view = (association: unknown = null, version = 1) => ({
  experienceId: item.id,
  version,
  association,
})
const response = (data: unknown) => ({ data: { data } })
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(experienceApi.detail).mockResolvedValue(item)
})
it('projects only authorized event fields', async () => {
  vi.mocked(http.get).mockResolvedValue(response(view({ ...association, contact: 'private' })))
  expect((await eventLinkApi.read(item.id)).association).toEqual(association)
})
it.each([
  { referenceType: 'OFFICIAL' },
  { scopeId: '0' },
  { competitionRevisionId: '9223372036854775808' },
  { editionName: '' },
  { categoryCode: 'UNKNOWN' },
  { scopeName: 123 },
  { linkedAt: 'invalid' },
])('rejects unsafe event reference %j', async (changes) => {
  vi.mocked(http.get).mockResolvedValue(response(view({ ...association, ...changes })))
  await expect(eventLinkApi.read(item.id)).rejects.toThrow()
})
it('historical read requires exact version and uses no candidate or content reads', async () => {
  vi.mocked(http.get).mockResolvedValue(response(view(association, 2)))
  await expect(eventLinkApi.context(item.id, 1, '', 1)).rejects.toThrow()
  const result = await eventLinkApi.context(item.id, 1, '', 2)
  expect(result).toEqual({ view: view(association, 2), candidates: null, otherTeam: null })
  expect(experienceApi.detail).not.toHaveBeenCalled()
  expect(http.get).toHaveBeenLastCalledWith(`/me/experiences/${item.id}/revisions/2/event-link`)
})
it('search and page are explicit and candidate fields are projected', async () => {
  vi.mocked(http.get).mockResolvedValue(
    response({ items: [{ ...candidate, secret: 'private' }], total: 21, page: 2, size: 20 }),
  )
  expect((await eventLinkApi.candidates(item.id, 2, '合成')).items).toEqual([candidate])
  expect(http.get).toHaveBeenCalledWith(`/me/experiences/${item.id}/event-link-candidates`, {
    params: { page: 2, size: 20, q: '合成' },
  })
})
it.each([
  { items: [candidate, candidate], total: 2, page: 1, size: 20 },
  { items: [], total: 1, page: 1, size: 20 },
  { items: [candidate], total: 1, page: 2, size: 20 },
])('rejects incomplete or repeated candidate pages %j', async (data) => {
  vi.mocked(http.get).mockResolvedValue(response(data))
  await expect(eventLinkApi.candidates(item.id)).rejects.toThrow()
})
it('current context requires same content and association versions', async () => {
  vi.mocked(http.get)
    .mockResolvedValueOnce(response(view(null, 2)))
    .mockResolvedValueOnce(response(view(null, 2)))
  await expect(eventLinkApi.context(item.id)).rejects.toThrow()
})
it('current context rejects candidates from another domain', async () => {
  vi.mocked(http.get)
    .mockResolvedValueOnce(response(view()))
    .mockResolvedValueOnce(response(view()))
    .mockResolvedValueOnce(
      response({ items: [{ ...candidate, categoryCode: 'SPORTS' }], total: 1, page: 1, size: 20 }),
    )
  await expect(eventLinkApi.context(item.id)).rejects.toThrow()
})
it('existing team association prevents reading event candidates', async () => {
  const team = {
    membershipId: '33',
    teamId: '11',
    scopeId: '22',
    competitionRevisionId: '44',
    competitionTitle: '合成',
    categoryCode: 'TECHNOLOGY',
    joinedAt: '2026-01-01T00:00:00Z',
    leftAtSnapshot: null,
    linkedAt: '2026-02-01T00:00:00Z',
    sourceType: 'SITE_MEMBERSHIP',
  }
  vi.mocked(http.get)
    .mockResolvedValueOnce(response(view()))
    .mockResolvedValueOnce(response(view(team)))
  const result = await eventLinkApi.context(item.id)
  expect(result.candidates).toBeNull()
  expect(result.otherTeam?.association?.membershipId).toBe('33')
  expect(http.get).toHaveBeenCalledTimes(2)
})
it('existing event association prevents reading team candidates', async () => {
  vi.mocked(http.get)
    .mockResolvedValueOnce(response(view()))
    .mockResolvedValueOnce(response(view(association)))
  const result = await teamLinkApi.context(item.id)
  expect(result.candidates).toBeNull()
  expect(result.otherEvent?.association?.scopeId).toBe('22')
  expect(http.get).toHaveBeenCalledTimes(2)
})
it.each(['team', 'event'])(
  'valid but simultaneous association kinds are rejected by %s context',
  async (kind) => {
    vi.mocked(http.get)
      .mockResolvedValueOnce(response(view(kind === 'team' ? teamAssociation : association)))
      .mockResolvedValueOnce(response(view(kind === 'team' ? association : teamAssociation)))
    await expect(
      kind === 'team' ? teamLinkApi.context(item.id) : eventLinkApi.context(item.id),
    ).rejects.toMatchObject({ status: 502 })
    expect(http.get).toHaveBeenCalledTimes(2)
  },
)
it('LINK pins selected source version and requires matching receipt', async () => {
  const body = {
    expectedVersion: 1,
    action: 'LINK' as const,
    scopeId: '22',
    expectedCompetitionRevisionId: '44',
  }
  vi.mocked(http.post).mockResolvedValue(response(view(association, 2)))
  expect((await eventLinkApi.change(item.id, body, 'original-key')).version).toBe(2)
  expect(http.post).toHaveBeenCalledWith(`/me/experiences/${item.id}/event-link`, body, {
    headers: { 'Idempotency-Key': 'original-key' },
  })
  vi.mocked(http.post).mockResolvedValue(
    response(view({ ...association, competitionRevisionId: '45' }, 2)),
  )
  await expect(eventLinkApi.change(item.id, body, 'original-key')).rejects.toThrow()
})
it('UNLINK requires null association and correct next revision', async () => {
  const body = {
    expectedVersion: 2,
    action: 'UNLINK' as const,
    scopeId: null,
    expectedCompetitionRevisionId: null,
  }
  vi.mocked(http.post).mockResolvedValue(response(view(null, 3)))
  expect((await eventLinkApi.change(item.id, body, 'key')).association).toBeNull()
  vi.mocked(http.post).mockResolvedValue(response(view(association, 3)))
  await expect(eventLinkApi.change(item.id, body, 'key')).rejects.toThrow()
})

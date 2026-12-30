import { it, expect, vi, beforeEach } from 'vitest'
import { http } from '../../../api/http'
import { positionExperienceApi } from './api'
import { context } from './testFixtures'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
it('projects draft fields without retaining unexpected private data', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...context.draft, secret: 'hidden' } } })
  expect(await positionExperienceApi.read('11')).not.toHaveProperty('secret')
  expect(http.get).toHaveBeenCalledWith('/me/teams/11/position-experience-draft')
})
it.each([
  { teamId: '12' },
  { teamVersion: 0 },
  { positions: [{ ...context.draft.positions[0], experienceRequirement: undefined }] },
  {
    positions: [
      {
        ...context.draft.positions[0],
        experienceRequirement: { mode: 'EXPECTED', expectedCount: 0 },
      },
    ],
  },
  {
    positions: [
      {
        ...context.draft.positions[0],
        experienceRequirement: { mode: 'UNLIMITED', expectedCount: 4 },
      },
    ],
  },
])('rejects invalid drafts %j', async (change) => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...context.draft, ...change } } })
  await expect(positionExperienceApi.read('11')).rejects.toThrow()
})
it('mismatched save receipt is not success', async () => {
  vi.mocked(http.put).mockResolvedValue({
    data: { data: { id: '11', version: 1, lifecycle: 'ACTIVE' } },
  })
  await expect(
    positionExperienceApi.save(
      '11',
      { expectedVersion: 1, positions: [] },
      'synthetic-operation-key',
    ),
  ).rejects.toThrow()
})

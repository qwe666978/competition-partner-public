import { beforeEach, it, expect, vi } from 'vitest'
import { http } from '../../../api/http'
import { positionLocationApi } from './api'
import { cityPage } from './cities'
import { context } from './testFixtures'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
it('projects private draft onto explicit fields', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...context.draft, secret: 'hidden' } } })
  const result = await positionLocationApi.read('11')
  expect(result).not.toHaveProperty('secret')
  expect(http.get).toHaveBeenCalledWith('/me/teams/11/position-location-draft')
})
it.each([
  { teamId: '12' },
  { teamVersion: 0 },
  {
    positions: [
      {
        ...context.draft.positions[0],
        locationRequirement: { mode: 'ANY_CITY', cities: [{ id: '1' }] },
      },
    ],
  },
  { positions: [{ ...context.draft.positions[0], unavailableCityIds: ['999'] }] },
])('rejects malformed draft %j', async (change) => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...context.draft, ...change } } })
  await expect(positionLocationApi.read('11')).rejects.toThrow()
})
it('rejects ambiguous save receipts', async () => {
  vi.mocked(http.put).mockResolvedValue({
    data: { data: { id: '11', version: 1, lifecycle: 'ACTIVE' } },
  })
  await expect(
    positionLocationApi.save(
      '11',
      { expectedVersion: 1, positions: [] },
      'synthetic-test-operation-key',
    ),
  ).rejects.toThrow()
})
it('city pages validate pagination and minimal city records', async () => {
  vi.mocked(http.get).mockResolvedValue({
    data: {
      data: {
        page: 1,
        size: 20,
        total: 1,
        items: [{ id: '2', regionName: '合成', cityName: '合成' }],
      },
    },
  })
  expect((await cityPage('合成', 1)).items).toHaveLength(1)
  vi.mocked(http.get).mockResolvedValue({
    data: { data: { page: 2, size: 20, total: 1, items: [] } },
  })
  await expect(cityPage('合成', 1)).rejects.toThrow()
})

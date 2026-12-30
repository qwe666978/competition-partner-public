import { it, expect, vi, beforeEach } from 'vitest'
import { http } from '../../../api/http'
import { personalLocationApi } from './api'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
const empty = {
  version: 0,
  mode: 'UNKNOWN',
  cities: [],
  unavailableCityIds: [],
  useForMatching: false,
  displaySummary: false,
}
beforeEach(() => vi.resetAllMocks())
it('accepts explicit default without inventing grants', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: empty } })
  expect(await personalLocationApi.read()).toEqual(empty)
})
it.each([
  { secret: 'private' },
  { cities: [{ id: '4', regionName: '合成', cityName: '合成' }] },
  { version: -1 },
  { displaySummary: true },
  { unavailableCityIds: ['4'] },
  { mode: 'ALL' },
])('fails closed for malformed reply %j', async (change) => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...empty, ...change } } })
  await expect(personalLocationApi.read()).rejects.toThrow()
})
it('mismatched saved city IDs are uncertain', async () => {
  vi.mocked(http.put).mockResolvedValue({
    data: {
      data: {
        ...empty,
        version: 2,
        mode: 'SELECTED_CITIES',
        cities: [{ id: '5', regionName: '合成', cityName: '合成' }],
      },
    },
  })
  await expect(
    personalLocationApi.save({
      expectedVersion: 1,
      mode: 'SELECTED_CITIES',
      cityIds: ['4'],
      useForMatching: false,
      displaySummary: false,
    }),
  ).rejects.toThrow()
})

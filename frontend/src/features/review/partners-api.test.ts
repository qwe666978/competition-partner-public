import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import { partnersApi, projectPartners } from './partners-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
const sample = () => ({ items: [{ userId: '2' }], total: 1, page: 1, size: 20 })
it('projects ids only and strips private profile and member fields', () =>
  expect(
    projectPartners(
      { ...sample(), items: [{ userId: '2', nickname: 'private', leftAt: 'private' }] },
      1,
      20,
    ),
  ).toEqual(sample()))
it.each([
  { total: -1 },
  { total: '1' },
  { page: 2 },
  { size: 50 },
  { items: [] },
  { items: [{ userId: '0' }] },
  { items: [{ userId: 2 }] },
  { total: 2, items: [{ userId: '2' }, { userId: '2' }] },
  { total: 2, items: [{ userId: '10' }, { userId: '2' }] },
])('rejects invalid, duplicated, incomplete or unsorted data %j', (change) =>
  expect(() => projectPartners({ ...sample(), ...change }, 1, 20)).toThrow(),
)
it('empty late pages are valid without implying no other cooperation', () =>
  expect(projectPartners({ items: [], total: 21, page: 3, size: 20 }, 3, 20).total).toBe(21))
it('sends only known filters and preserves long ids', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: sample() } })
  await partnersApi.list('9223372036854775807')
  expect(http.get).toHaveBeenCalledWith('/me/teams/9223372036854775807/cooperation-partners', {
    params: { page: 1, size: 20 },
  })
})
it.each([
  ['0', 1, 20],
  ['11', 0, 20],
  ['11', 1, 51],
  ['11', NaN, 20],
] as const)('rejects invalid input %s %s %s before HTTP', async (team, page, size) => {
  await expect(partnersApi.list(team, page, size)).rejects.toThrow()
  expect(http.get).not.toHaveBeenCalled()
})

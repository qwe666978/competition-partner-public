import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import { experienceApi } from './api'
import { awardApi } from './award-api'
import { awardIssues, normalizeAward } from './award-model'
import { item } from './testFixtures'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
vi.mock('./api', () => ({ experienceApi: { detail: vi.fn() } }))
const award = {
  awardId: '22222222-2222-4222-8222-222222222222',
  name: '合成奖项（非真实）',
  levelText: '',
  awardedOn: null,
  sourceType: 'USER_CLAIM' as const,
  createdAt: '2026-11-22T00:00:00Z',
}
const view = (awards: unknown[] = [], version = 1) => ({ experienceId: item.id, version, awards })
const response = (data: unknown) => ({ data: { data } })
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(experienceApi.detail).mockResolvedValue(item)
})
it('reads minimal self-claim fields and drops evidence or private extras', async () => {
  vi.mocked(http.get).mockResolvedValue(response(view([{ ...award, evidenceUrl: 'private' }])))
  expect((await awardApi.read(item.id)).awards).toEqual([award])
})
it.each([
  { sourceType: 'OFFICIAL' },
  { awardId: '7' },
  { name: '' },
  { levelText: null },
  { awardedOn: '2026-02-30' },
  { createdAt: 'bad' },
  { name: 'x\n' },
])('rejects invalid award contract %j', async (changes) => {
  vi.mocked(http.get).mockResolvedValue(response(view([{ ...award, ...changes }])))
  await expect(awardApi.read(item.id)).rejects.toThrow()
})
it('rejects duplicate award IDs and oversized lists', async () => {
  vi.mocked(http.get).mockResolvedValue(response(view([award, award])))
  await expect(awardApi.read(item.id)).rejects.toThrow()
  vi.mocked(http.get).mockResolvedValue(response(view(Array(101).fill(award))))
  await expect(awardApi.read(item.id)).rejects.toThrow()
})
it('historical read requires exact requested version and does not read current content', async () => {
  vi.mocked(http.get).mockResolvedValue(response(view([award], 2)))
  await expect(awardApi.context(item.id, 1)).rejects.toThrow()
  expect(await awardApi.context(item.id, 2)).toEqual(view([award], 2))
  expect(experienceApi.detail).not.toHaveBeenCalled()
  expect(http.get).toHaveBeenLastCalledWith(`/me/experiences/${item.id}/revisions/2/awards`)
})
it('current context stops when content and award versions differ', async () => {
  vi.mocked(http.get).mockResolvedValue(response(view([], 2)))
  await expect(awardApi.context(item.id)).rejects.toThrow()
})
it('accepts empty current view without fabricating no-award fact', async () => {
  vi.mocked(http.get).mockResolvedValue(response(view()))
  expect(await awardApi.context(item.id)).toEqual(view())
})
it('add uses minimal command and checks the new item and preserved prior award', async () => {
  const body = {
    expectedVersion: 1,
    name: '合成新增奖项',
    levelText: '自述等级',
    awardedOn: '2024-02-29',
  }
  const added = { ...award, ...body, awardId: '33333333-3333-4333-8333-333333333333' }
  vi.mocked(http.post).mockResolvedValue(response(view([award, added], 2)))
  expect((await awardApi.add(item.id, body, 'original-key', [award])).awards).toHaveLength(2)
  expect(http.post).toHaveBeenCalledWith(`/me/experiences/${item.id}/awards`, body, {
    headers: { 'Idempotency-Key': 'original-key' },
  })
  vi.mocked(http.post).mockResolvedValue(
    response(view([{ ...award, name: '旧奖项被意外改写' }, added], 2)),
  )
  await expect(awardApi.add(item.id, body, 'original-key', [award])).rejects.toThrow()
})
it.each(['version', 'missing', 'name', 'date'])(
  'rejects incomplete or wrong %s receipt',
  async (defect) => {
    const body = { expectedVersion: 1, name: award.name, levelText: '', awardedOn: null }
    const result = view(
      defect === 'missing'
        ? []
        : [
            {
              ...award,
              ...(defect === 'name'
                ? { name: '不同内容' }
                : defect === 'date'
                  ? { awardedOn: '2026-01-01' }
                  : {}),
            },
          ],
      defect === 'version' ? 3 : 2,
    )
    vi.mocked(http.post).mockResolvedValue(response(result))
    await expect(awardApi.add(item.id, body, 'key', [])).rejects.toThrow()
  },
)
it('normalizes without inventing date or level and validates raw controls and codepoints', () => {
  expect(normalizeAward({ name: ' 合成 ', levelText: ' ', awardedOn: '' })).toEqual({
    name: '合成',
    levelText: '',
    awardedOn: null,
  })
  expect(
    awardIssues({ name: '奖'.repeat(100), levelText: '🥇'.repeat(100), awardedOn: '2024-02-29' }),
  ).toEqual([])
  for (const v of [
    { name: '' },
    { name: 'x'.repeat(101) },
    { name: 'x\n' },
    { awardedOn: '2026-02-30' },
  ])
    expect(awardIssues({ name: 'x', levelText: '', awardedOn: null, ...v }).length).toBeGreaterThan(
      0,
    )
})

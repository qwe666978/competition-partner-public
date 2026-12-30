import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { filters, readCandidates } from './api'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn() },
}))
const item = {
  teamName: '合成测试团队',
  positionTitle: '合成开发岗位',
  preview: {
    teamId: '11',
    recruitmentVersion: 3,
    positionCode: 'DEV',
    evaluatedAt: '2026-12-03T00:00:00Z',
    ruleVersion: 'rule-v1',
    status: 'NEEDS_CONFIRMATION',
    message: '部分条件待确认',
  },
}
const page = () => ({
  items: [structuredClone(item)],
  hasMore: false,
  nextCursor: null,
  notice: '仅为待确认列表',
})
function response(value: unknown) {
  vi.mocked(http.get).mockResolvedValue({ data: { data: value } })
}
beforeEach(() => {
  vi.resetAllMocks()
  response(page())
})
it('reads only selected public filters without actor identity', async () => {
  expect(
    await readCandidates(filters({ sort: 'DEADLINE_ASC', categoryCode: 'ARTS', cursor: 'abc' })),
  ).toEqual(page())
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/me/matches/positions', {
    params: { sort: 'DEADLINE_ASC', categoryCode: 'ARTS', cursor: 'abc' },
  })
})
it.each([
  { userId: '2' },
  { sort: ['APPROVED_DESC', 'DEADLINE_ASC'] },
  { sort: 'SCORE' },
  { categoryCode: 'ESPORTS' },
  { cursor: '' },
  { cursor: 'a'.repeat(257) },
  { cursor: ['abc'] },
  { cursor: 'a/b' },
])('rejects bad filters %j before request', async (q) => {
  expect(() => filters(q)).toThrow()
  expect(http.get).not.toHaveBeenCalled()
})
it('sends an explicit sports filter without identity or private preferences', async () => {
  await readCandidates(filters({ categoryCode: 'SPORTS', sort: 'DEADLINE_ASC', cursor: 'abc' }))
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/me/matches/positions', {
    params: { categoryCode: 'SPORTS', sort: 'DEADLINE_ASC', cursor: 'abc' },
  })
})
it('keeps the default query free of a category so the server retains four domains', async () => {
  await readCandidates(filters({}))
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/me/matches/positions', {
    params: { sort: 'APPROVED_DESC' },
  })
})
it.each([{ score: 99 }, { levelIndex: 5, venueIds: ['1'] }])(
  'rejects expanded sports preview %j',
  async (extra) => {
    response({ ...page(), items: [{ ...item, preview: { ...item.preview, ...extra } }] })
    await expect(readCandidates(filters({ categoryCode: 'SPORTS' }))).rejects.toMatchObject({
      status: 502,
    })
  },
)
it.each([
  { score: 99 },
  { total: 5 },
  { hasMore: true },
  { nextCursor: 'abc' },
  { items: null },
  { items: Array(21).fill(item) },
  { notice: '' },
])('rejects expanded or inconsistent page %j', async (patch) => {
  response({ ...page(), ...patch })
  await expect(readCandidates(filters({}))).rejects.toMatchObject({ status: 502 })
})
it.each([
  { status: 'RANKED' },
  { score: 99 },
  { teamId: '9223372036854775808' },
  { positionCode: '../x' },
  { recruitmentVersion: '3' },
  { ruleVersion: 'future' },
  { evaluatedAt: 'bad' },
  { message: null },
])('rejects unsafe preview %j', async (patch) => {
  response({ ...page(), items: [{ ...item, preview: { ...item.preview, ...patch } }] })
  await expect(readCandidates(filters({}))).rejects.toMatchObject({ status: 502 })
})
it('accepts an empty intermediate batch and rejects a repeated cursor', async () => {
  response({ items: [], hasMore: true, nextCursor: 'next', notice: '待确认' })
  expect((await readCandidates(filters({}))).hasMore).toBe(true)
  await expect(readCandidates(filters({ cursor: 'next' }))).rejects.toMatchObject({ status: 502 })
})
it('rejects duplicate positions and extra private item fields', async () => {
  response({ ...page(), items: [item, item] })
  await expect(readCandidates(filters({}))).rejects.toMatchObject({ status: 502 })
  response({ ...page(), items: [{ ...item, contact: 'private' }] })
  await expect(readCandidates(filters({}))).rejects.toMatchObject({ status: 502 })
})

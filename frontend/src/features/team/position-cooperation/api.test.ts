import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { teamApi } from '../api'
import { moderationApi } from '../../competition/moderation/api'
import { positionCooperationApi } from './api'
import { context } from './testFixtures'
import { toForm, updateBody } from './model'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
vi.mock('../api', () => ({ teamApi: { detail: vi.fn() } }))
vi.mock('../../competition/moderation/api', () => ({ moderationApi: { publicDetail: vi.fn() } }))
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(http.get).mockResolvedValue({ data: { data: structuredClone(context.draft) } })
  vi.mocked(teamApi.detail).mockResolvedValue(context.team)
  vi.mocked(moderationApi.publicDetail).mockResolvedValue(context.source!)
})
it('encodes IDs and strips unexpected private fields from response', async () => {
  vi.mocked(http.get).mockResolvedValue({
    data: {
      data: {
        ...context.draft,
        teamId: '11/x',
        email: 'secret',
        positions: [{ ...context.draft.positions[0], userId: 'secret' }],
      },
    },
  })
  const result = await positionCooperationApi.read('11/x')
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/me/teams/11%2Fx/position-cooperation-draft')
  expect(result).not.toHaveProperty('email')
  expect(result.positions[0]).not.toHaveProperty('userId')
})
it.each([
  { teamId: '12' },
  { teamVersion: 0 },
  { teamVersion: 1.5 },
  { teamVersion: Number.MAX_SAFE_INTEGER + 1 },
  { reviewStatus: 'BAD' },
  { lifecycle: 'BAD' },
  { positions: null },
  { positions: [{}] },
  { positions: Array(21).fill(context.draft.positions[0]) },
  { positions: [context.draft.positions[0], context.draft.positions[0]] },
])('rejects malformed draft %j', async (fields) => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...context.draft, ...fields } } })
  await expect(positionCooperationApi.read('11')).rejects.toMatchObject({ status: 502 })
})
it('zero positions is valid readonly; failure does not read team or personal data', async () => {
  vi.mocked(http.get).mockResolvedValueOnce({ data: { data: { ...context.draft, positions: [] } } })
  expect((await positionCooperationApi.read('11')).positions).toEqual([])
  vi.mocked(http.get).mockRejectedValueOnce(new Error('denied'))
  await expect(positionCooperationApi.context('11')).rejects.toThrow()
  expect(teamApi.detail).not.toHaveBeenCalled()
  expect(moderationApi.publicDetail).not.toHaveBeenCalled()
})
it('missing source is readonly, never fabricated', async () => {
  vi.mocked(moderationApi.publicDetail).mockRejectedValue(new Error('offline'))
  expect((await positionCooperationApi.context('11')).source).toBeNull()
})
it('sends only complete versioned body and key', async () => {
  const body = updateBody(1, toForm(context.draft.positions))
  vi.mocked(http.put).mockResolvedValue({
    data: { data: { id: '11', version: 2, lifecycle: 'ACTIVE' } },
  })
  await positionCooperationApi.save('11', body, 'key')
  expect(http.put).toHaveBeenCalledExactlyOnceWith(
    '/me/teams/11/position-cooperation-draft',
    body,
    {
      headers: { 'Idempotency-Key': 'key' },
    },
  )
})
it.each([
  null,
  { id: '12', version: 2, lifecycle: 'ACTIVE' },
  { id: '11', version: 1, lifecycle: 'ACTIVE' },
  { id: '11', version: 3, lifecycle: 'ACTIVE' },
  { id: '11', version: 2, lifecycle: 'COMPLETED' },
])('invalid receipt is uncertain %j', async (receipt) => {
  vi.mocked(http.put).mockResolvedValue({ data: { data: receipt } })
  await expect(
    positionCooperationApi.save('11', updateBody(1, toForm(context.draft.positions)), 'key'),
  ).rejects.toMatchObject({ status: 502 })
})

it.each([undefined, null, 1, 'HYBRID', { mode: 'EITHER' }])(
  'rejects missing/foreign cooperation mode %j',
  async (cooperationRequirement) => {
    vi.mocked(http.get).mockResolvedValue({
      data: {
        data: {
          ...context.draft,
          positions: [{ ...context.draft.positions[0], cooperationRequirement }],
        },
      },
    })
    await expect(positionCooperationApi.read('11')).rejects.toMatchObject({ status: 502 })
  },
)

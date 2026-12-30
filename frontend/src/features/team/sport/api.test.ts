import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { teamSportApi as api } from './api'
import { isSportRule, isSportSnapshot, updateBody } from './model'
import { sport, context } from './testFixtures'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
const result = (data: unknown) => ({ data: { data } })
it('distinguishes missing, unknown and disabled current choice from a frozen snapshot', () => {
  expect(isSportRule(undefined)).toBe(false)
  expect(isSportRule({ mode: 'UNKNOWN', sport: null })).toBe(true)
  expect(isSportRule({ mode: 'SELECTED', sport: { ...sport, enabled: false } })).toBe(true)
  expect(isSportSnapshot({ mode: 'SELECTED', sport: { ...sport, enabled: false } })).toBe(false)
  expect(isSportSnapshot({ mode: 'SELECTED', sport })).toBe(true)
  for (const value of [
    { mode: 'UNKNOWN', sport },
    { mode: 'SELECTED', sport: null },
    { mode: 'UNKNOWN', sport: null, userId: '2' },
  ])
    expect(isSportRule(value)).toBe(false)
})
it('strict body separates unknown and selected with a positive safe team version', () => {
  expect(updateBody(1, 'UNKNOWN', null)).toEqual({
    expectedVersion: 1,
    mode: 'UNKNOWN',
    sportId: null,
  })
  expect(() => updateBody(1, 'UNKNOWN', '8')).toThrow()
  expect(() => updateBody(0, 'SELECTED', '8')).toThrow()
  expect(() => updateBody(Number.MAX_SAFE_INTEGER, 'UNKNOWN', null)).toThrow()
})
it('reads current disabled drafts but refuses wrong team or incomplete records', async () => {
  const draft = {
    ...context.draft,
    sportRequirement: { mode: 'SELECTED', sport: { ...sport, enabled: false } },
  }
  vi.mocked(http.get).mockResolvedValue(result(draft))
  expect((await api.read('11')).sportRequirement.sport?.enabled).toBe(false)
  vi.mocked(http.get).mockResolvedValue(result({ ...draft, teamId: '12' }))
  await expect(api.read('11')).rejects.toThrow('完整核对')
  vi.mocked(http.get).mockResolvedValue(result({ ...draft, sportRequirement: undefined }))
  await expect(api.read('11')).rejects.toThrow('完整核对')
})
it('sends exact body and key without trusting an operator, validates receipt version', async () => {
  vi.mocked(http.put).mockResolvedValue(result({ id: '11', version: 2, lifecycle: 'ACTIVE' }))
  await api.save('11', updateBody(1, 'SELECTED', '8'), 'sport-key-1234567890')
  expect(http.put).toHaveBeenCalledExactlyOnceWith(
    '/me/teams/11/sport-draft',
    { expectedVersion: 1, mode: 'SELECTED', sportId: '8' },
    { headers: { 'Idempotency-Key': 'sport-key-1234567890' } },
  )
  vi.mocked(http.put).mockResolvedValue(result({ id: '11', version: 3, lifecycle: 'ACTIVE' }))
  await expect(
    api.save('11', updateBody(1, 'UNKNOWN', null), 'sport-key-1234567890'),
  ).rejects.toThrow('完整核对')
})

import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { teamGameApi as api } from './api'
import { isGameRule, isGameSnapshot, updateBody } from './model'
import { game, context } from './testFixtures'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
const result = (data: unknown) => ({ data: { data } })
it('distinguishes missing, unknown and disabled current choice from a frozen snapshot', () => {
  expect(isGameRule(undefined)).toBe(false)
  expect(isGameRule({ mode: 'UNKNOWN', game: null })).toBe(true)
  expect(isGameRule({ mode: 'SELECTED', game: { ...game, enabled: false } })).toBe(true)
  expect(isGameSnapshot({ mode: 'SELECTED', game: { ...game, enabled: false } })).toBe(false)
  expect(isGameSnapshot({ mode: 'SELECTED', game })).toBe(true)
  for (const value of [
    { mode: 'UNKNOWN', game },
    { mode: 'SELECTED', game: null },
    { mode: 'UNKNOWN', game: null, userId: '2' },
  ])
    expect(isGameRule(value)).toBe(false)
})
it('strict body separates unknown and selected with a positive safe team version', () => {
  expect(updateBody(1, 'UNKNOWN', null)).toEqual({
    expectedVersion: 1,
    mode: 'UNKNOWN',
    gameId: null,
  })
  expect(() => updateBody(1, 'UNKNOWN', '8')).toThrow()
  expect(() => updateBody(0, 'SELECTED', '8')).toThrow()
  expect(() => updateBody(Number.MAX_SAFE_INTEGER, 'UNKNOWN', null)).toThrow()
})
it('reads current disabled drafts but refuses wrong team or incomplete records', async () => {
  const draft = {
    ...context.draft,
    gameRequirement: { mode: 'SELECTED', game: { ...game, enabled: false } },
  }
  vi.mocked(http.get).mockResolvedValue(result(draft))
  expect((await api.read('11')).gameRequirement.game?.enabled).toBe(false)
  vi.mocked(http.get).mockResolvedValue(result({ ...draft, teamId: '12' }))
  await expect(api.read('11')).rejects.toThrow('完整核对')
  vi.mocked(http.get).mockResolvedValue(result({ ...draft, gameRequirement: undefined }))
  await expect(api.read('11')).rejects.toThrow('完整核对')
})
it('sends exact body and key without trusting an operator, validates receipt version', async () => {
  vi.mocked(http.put).mockResolvedValue(result({ id: '11', version: 2, lifecycle: 'ACTIVE' }))
  await api.save('11', updateBody(1, 'SELECTED', '8'), 'game-key-1234567890')
  expect(http.put).toHaveBeenCalledExactlyOnceWith(
    '/me/teams/11/game-draft',
    { expectedVersion: 1, mode: 'SELECTED', gameId: '8' },
    { headers: { 'Idempotency-Key': 'game-key-1234567890' } },
  )
  vi.mocked(http.put).mockResolvedValue(result({ id: '11', version: 3, lifecycle: 'ACTIVE' }))
  await expect(
    api.save('11', updateBody(1, 'UNKNOWN', null), 'game-key-1234567890'),
  ).rejects.toThrow('完整核对')
})
it('rejects extra receipt authority and hidden control characters', async () => {
  expect(isGameRule({ mode: 'SELECTED', game: { ...game, name: '隐\u200b藏' } })).toBe(false)
  vi.mocked(http.put).mockResolvedValue(
    result({ id: '11', version: 2, lifecycle: 'ACTIVE', role: 'ADMIN' }),
  )
  await expect(
    api.save('11', updateBody(1, 'UNKNOWN', null), 'game-key-1234567890'),
  ).rejects.toThrow('完整核对')
})

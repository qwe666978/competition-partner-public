import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { teamPlatformApi as api } from './api'
import { isPlatformRule, isPlatformSnapshot, updateBody } from './editorModel'
import { game, context } from './testFixtures'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
const result = (data: unknown) => ({ data: { data } })
it('distinguishes missing, unknown and disabled current choice from a frozen snapshot', () => {
  expect(isPlatformRule(undefined)).toBe(false)
  expect(isPlatformRule({ mode: 'UNKNOWN', platform: null })).toBe(true)
  expect(isPlatformRule({ mode: 'SELECTED', platform: { ...game, enabled: false } })).toBe(true)
  expect(isPlatformSnapshot({ mode: 'SELECTED', platform: { ...game, enabled: false } })).toBe(
    false,
  )
  expect(isPlatformSnapshot({ mode: 'SELECTED', platform: game })).toBe(true)
  for (const value of [
    { mode: 'UNKNOWN', platform: game },
    { mode: 'SELECTED', platform: null },
    { mode: 'UNKNOWN', game: null, userId: '2' },
  ])
    expect(isPlatformRule(value)).toBe(false)
})
it('strict body separates unknown and selected with a positive safe team version', () => {
  expect(updateBody(1, 'UNKNOWN', null)).toEqual({
    expectedVersion: 1,
    mode: 'UNKNOWN',
    platformId: null,
  })
  expect(() => updateBody(1, 'UNKNOWN', '8')).toThrow()
  expect(() => updateBody(0, 'SELECTED', '8')).toThrow()
  expect(() => updateBody(Number.MAX_SAFE_INTEGER, 'UNKNOWN', null)).toThrow()
})
it('reads current disabled drafts but refuses wrong team or incomplete records', async () => {
  const draft = {
    ...context.draft,
    gamePlatformRequirement: { mode: 'SELECTED', platform: { ...game, enabled: false } },
  }
  vi.mocked(http.get).mockResolvedValue(result(draft))
  expect((await api.read('11')).gamePlatformRequirement.platform?.enabled).toBe(false)
  vi.mocked(http.get).mockResolvedValue(result({ ...draft, teamId: '12' }))
  await expect(api.read('11')).rejects.toThrow('完整核对')
  vi.mocked(http.get).mockResolvedValue(result({ ...draft, gamePlatformRequirement: undefined }))
  await expect(api.read('11')).rejects.toThrow('完整核对')
})
it('sends exact body and key without trusting an operator, validates receipt version', async () => {
  vi.mocked(http.put).mockResolvedValue(result({ id: '11', version: 2, lifecycle: 'ACTIVE' }))
  await api.save('11', updateBody(1, 'SELECTED', '8'), 'game-key-1234567890')
  expect(http.put).toHaveBeenCalledExactlyOnceWith(
    '/me/teams/11/game-platform-draft',
    { expectedVersion: 1, mode: 'SELECTED', platformId: '8' },
    { headers: { 'Idempotency-Key': 'game-key-1234567890' } },
  )
  vi.mocked(http.put).mockResolvedValue(result({ id: '11', version: 3, lifecycle: 'ACTIVE' }))
  await expect(
    api.save('11', updateBody(1, 'UNKNOWN', null), 'game-key-1234567890'),
  ).rejects.toThrow('完整核对')
})
it('rejects extra receipt authority and hidden control characters', async () => {
  expect(isPlatformRule({ mode: 'SELECTED', platform: { ...game, name: '隐\u200b藏' } })).toBe(
    false,
  )
  vi.mocked(http.put).mockResolvedValue(
    result({ id: '11', version: 2, lifecycle: 'ACTIVE', role: 'ADMIN' }),
  )
  await expect(
    api.save('11', updateBody(1, 'UNKNOWN', null), 'game-key-1234567890'),
  ).rejects.toThrow('完整核对')
})

it('catalog reads only the requested public game platform dictionary', async () => {
  vi.mocked(http.get).mockResolvedValue(
    result({
      items: [{ id: '8', code: 'PLATFORM', name: '合成平台' }],
      page: 1,
      size: 20,
      total: 1,
    }),
  )
  await api.catalog('9', 1, '合成')
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/matching-games/9/platforms', {
    params: { page: 1, size: 20, keyword: '合成' },
  })
})
it('context keeps the separately versioned parent for coherence checks', async () => {
  vi.mocked(http.get)
    .mockResolvedValueOnce(result(context.draft))
    .mockResolvedValueOnce(result(context.team))
    .mockResolvedValueOnce(result(context.parent))
    .mockResolvedValueOnce(result(context.source))
  const c = await api.context('11')
  expect(c.parent).toEqual(context.parent)
  expect(c.draft).toEqual(context.draft)
})

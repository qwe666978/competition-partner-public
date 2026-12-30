import { afterEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import { esportsEnabled, isEsportsPath, loadFeatures } from './features'

afterEach(() => {
  vi.restoreAllMocks()
  esportsEnabled.value = false
})

it('defaults to closed and does not classify sports or historical resume routes as esports', () => {
  expect(esportsEnabled.value).toBe(false)
  for (const path of ['/account/game-regions', '/admin/matching-games', '/account/teams/12/game'])
    expect(isEsportsPath(path)).toBe(true)
  for (const path of ['/account/sport-levels', '/competitions/12', '/account/experiences'])
    expect(isEsportsPath(path)).toBe(false)
})

it('follows the running server and fails closed on unreadable configuration', async () => {
  const get = vi.spyOn(http, 'get')
  get.mockResolvedValueOnce({ data: { data: { esportsEnabled: true } } })
  await loadFeatures()
  expect(esportsEnabled.value).toBe(true)
  get.mockRejectedValueOnce(new Error('offline'))
  await loadFeatures()
  expect(esportsEnabled.value).toBe(false)
  get.mockResolvedValueOnce({ data: { data: { esportsEnabled: false } } })
  await loadFeatures()
  expect(esportsEnabled.value).toBe(false)
})

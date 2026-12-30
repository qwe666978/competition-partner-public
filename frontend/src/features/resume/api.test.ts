import { beforeEach, it, expect, vi } from 'vitest'
import { http } from '../../api/http'
import { experienceApi } from './api'
import { normalized } from './model'
import { item } from './testFixtures'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
it('projects only allowed fields from private detail', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...item, requestKey: 'hidden' } } })
  expect(await experienceApi.detail(item.id)).toEqual(item)
})
it('rejects wrong object and unsafe visibility', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: item } })
  await expect(experienceApi.detail('other')).rejects.toThrow()
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...item, visibility: 'PUBLIC' } } })
  await expect(experienceApi.detail(item.id)).rejects.toThrow()
})
it.each([{ total: 0 }, { page: 2 }, { size: 1 }, { items: [item, item] }, { total: -1 }])(
  'rejects incoherent page %j',
  (change) => {
    vi.mocked(http.get).mockResolvedValue({
      data: { data: { items: [item], total: 1, page: 1, size: 20, ...change } },
    })
    return expect(experienceApi.list()).rejects.toThrow()
  },
)
it('checks create receipt against normalized original request', async () => {
  const body = normalized(item)
  vi.mocked(http.post).mockResolvedValue({ data: { data: item } })
  expect(await experienceApi.create(body, 'same-key')).toEqual(item)
  expect(http.post).toHaveBeenCalledWith('/me/experiences', body, {
    headers: { 'Idempotency-Key': 'same-key' },
  })
  vi.mocked(http.post).mockResolvedValue({ data: { data: { ...item, title: 'changed' } } })
  await expect(experienceApi.create(body, 'same-key')).rejects.toThrow()
})
it('does not accept a later revision as the original creation receipt', async () => {
  vi.mocked(http.post).mockResolvedValue({ data: { data: { ...item, version: 2 } } })
  await expect(experienceApi.create(normalized(item), 'same-key')).rejects.toThrow()
})

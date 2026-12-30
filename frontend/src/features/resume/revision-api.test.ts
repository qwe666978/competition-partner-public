import { beforeEach, it, expect, vi } from 'vitest'
import { http } from '../../api/http'
import { experienceApi } from './api'
import { normalized } from './model'
import { item } from './testFixtures'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), patch: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
const revision = {
  ...normalized(item),
  version: 1,
  sourceType: 'USER_CLAIM',
  recordedAt: item.createdAt,
}
it('projects history and sends bounded pagination', async () => {
  vi.mocked(http.get).mockResolvedValue({
    data: { data: { items: [{ ...revision, secret: 'hidden' }], total: 1, page: 1, size: 20 } },
  })
  const h = await experienceApi.history(item.id)
  expect(h.items[0]).not.toHaveProperty('secret')
  expect(http.get).toHaveBeenCalledWith(`/me/experiences/${item.id}/revisions`, {
    params: { page: 1, size: 20 },
  })
})
it.each([
  { total: 0 },
  { page: 2 },
  { items: [{ ...revision, version: 2 }] },
  { items: [{ ...revision, sourceType: 'VERIFIED' }] },
  { items: [{ ...revision, recordedAt: 'bad' }] },
  { items: [] },
])('rejects incoherent history %j', (change) => {
  vi.mocked(http.get).mockResolvedValue({
    data: { data: { items: [revision], total: 1, page: 1, size: 20, ...change } },
  })
  return expect(experienceApi.history(item.id)).rejects.toThrow()
})
it('checks update id, version and content before accepting receipt', async () => {
  const body = { expectedVersion: 1, content: normalized(item) }
  vi.mocked(http.patch).mockResolvedValue({ data: { data: { ...item, version: 2 } } })
  expect((await experienceApi.update(item.id, body, 'same-key')).version).toBe(2)
  expect(http.patch).toHaveBeenCalledWith(`/me/experiences/${item.id}`, body, {
    headers: { 'Idempotency-Key': 'same-key' },
  })
  vi.mocked(http.patch).mockResolvedValue({ data: { data: { ...item, version: 3 } } })
  await expect(experienceApi.update(item.id, body, 'same-key')).rejects.toThrow()
})

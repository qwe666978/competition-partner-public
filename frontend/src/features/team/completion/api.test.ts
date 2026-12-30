import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { teamApi } from '../api'
vi.mock('../../../api/http', () => ({ http: { post: vi.fn(), get: vi.fn() } }))
beforeEach(() => {
  vi.resetAllMocks()
})
it('uses the encoded team route with only version, reason and idempotency header', async () => {
  const receipt = { id: '11', version: 5, lifecycle: 'COMPLETED' }
  vi.mocked(http.post).mockResolvedValue({ data: { data: receipt } })
  const body = { expectedVersion: 4, reason: '合成结束说明', confirmed: true as const }
  expect(await teamApi.complete('a/b', body, 'same-key')).toEqual(receipt)
  expect(http.post).toHaveBeenCalledWith('/me/teams/a%2Fb/complete', body, {
    headers: { 'Idempotency-Key': 'same-key' },
  })
})

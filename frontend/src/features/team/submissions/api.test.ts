import { afterEach, it, expect, vi } from 'vitest'
import { http } from '../../../api/http'
import { submissionApi } from './api'
afterEach(() => vi.restoreAllMocks())
it('list encodes the object identifier and sends bounded pagination', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: { items: [] } } })
  await submissionApi.list('11/x', 2)
  expect(get).toHaveBeenCalledWith('/me/teams/11%2Fx/recruitment-submissions', {
    params: { page: 2, size: 20 },
  })
})
it('detail scopes the encoded submission under its team', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: { id: '71' } } })
  await submissionApi.detail('11', '71/x')
  expect(get).toHaveBeenCalledWith('/me/teams/11/recruitment-submissions/71%2Fx')
})
it('submit carries an idempotency key without client actor or role', async () => {
  const post = vi.spyOn(http, 'post').mockResolvedValue({ data: { data: { id: '71' } } })
  const body = { expectedVersion: 3, eligibilityAcknowledged: true }
  await submissionApi.submit('11', body, 'demo-key')
  expect(post).toHaveBeenCalledWith('/me/teams/11/recruitment-submissions', body, {
    headers: { 'Idempotency-Key': 'demo-key' },
  })
})
it('withdraw targets only that submission with version and reason', async () => {
  const post = vi.spyOn(http, 'post').mockResolvedValue({ data: { data: { id: '71' } } })
  const body = { expectedVersion: 4, reason: '核对资料' }
  await submissionApi.withdraw('11', '71', body, 'demo-key')
  expect(post).toHaveBeenCalledWith('/me/teams/11/recruitment-submissions/71/withdraw', body, {
    headers: { 'Idempotency-Key': 'demo-key' },
  })
})

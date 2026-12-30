import { afterEach, expect, it, vi } from 'vitest'
import { http, ApiError } from '../../../api/http'
import { teamApi } from '../api'
import { moderationApi } from '../../competition/moderation/api'
import { migrationApi } from './api'
import { context, receipt } from './testFixtures'
import { migrationRequest } from './rules'
afterEach(() => vi.restoreAllMocks())
it('encodes identifiers and sends only the seven command fields with the stable operation header', async () => {
  const post = vi.spyOn(http, 'post').mockResolvedValue({ data: { data: receipt } })
  const body = {
    ...migrationRequest(context, '核对'),
    actor: '1',
    role: 'ADMIN',
    creationRevisionId: 99,
  }
  expect(await migrationApi.migrate('11/other', body, 'synthetic-key-123456')).toEqual(receipt)
  expect(post).toHaveBeenCalledWith(
    '/me/teams/11%2Fother/source-migrations',
    migrationRequest(context, '核对'),
    { headers: { 'Idempotency-Key': 'synthetic-key-123456' } },
  )
})
it('reads a preview without query parameters or a write request', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: context.preview } })
  expect(await migrationApi.preview('11/other')).toEqual(context.preview)
  expect(get).toHaveBeenCalledWith('/me/teams/11%2Fother/source-migration-preview')
})
it('authorizes private team context first and never probes public source after a private denial', async () => {
  vi.spyOn(teamApi, 'detail').mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '无权' }),
  )
  const get = vi.spyOn(http, 'get')
  const source = vi.spyOn(moderationApi, 'publicDetail')
  await expect(migrationApi.context('11')).rejects.toBeInstanceOf(ApiError)
  expect(get).not.toHaveBeenCalled()
  expect(source).not.toHaveBeenCalled()
})
it('retains unavailable public details as a non-actionable read error', async () => {
  vi.spyOn(teamApi, 'detail').mockResolvedValue(context.team)
  vi.spyOn(migrationApi, 'preview').mockResolvedValue(context.preview)
  vi.spyOn(moderationApi, 'publicDetail').mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '来源不可用' }),
  )
  expect(await migrationApi.context('11')).toMatchObject({
    source: null,
    sourceError: '来源不可用',
  })
})
it.each([401, 403])(
  'does not downgrade a source authentication failure %i into a mere warning',
  async (status) => {
    vi.spyOn(teamApi, 'detail').mockResolvedValue(context.team)
    vi.spyOn(migrationApi, 'preview').mockResolvedValue(context.preview)
    vi.spyOn(moderationApi, 'publicDetail').mockRejectedValue(
      new ApiError(status, { code: 'DENIED', message: '权限变化' }),
    )
    await expect(migrationApi.context('11')).rejects.toBeInstanceOf(ApiError)
  },
)

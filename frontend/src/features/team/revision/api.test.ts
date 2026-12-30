import { expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { teamApi } from '../api'
it('encodes team identifiers and forwards only version and the idempotency header', async () => {
  const result = { teamId: '11', version: 5, baseSubmissionId: '71' }
  const post = vi.spyOn(http, 'post').mockResolvedValueOnce({ data: { data: result } })
  try {
    expect(
      await teamApi.reviseRecruitment('11/other', { expectedVersion: 4 }, 'synthetic-key-123456'),
    ).toEqual(result)
    expect(post).toHaveBeenCalledWith(
      '/me/teams/11%2Fother/recruitment-draft/revise',
      { expectedVersion: 4 },
      { headers: { 'Idempotency-Key': 'synthetic-key-123456' } },
    )
  } finally {
    post.mockRestore()
  }
})

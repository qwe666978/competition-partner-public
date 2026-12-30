import { expect, it, vi, beforeEach } from 'vitest'
import { loadOffer } from './offer'
import { publicRecruitmentApi } from '../public/api'
import { moderationApi } from '../../competition/moderation/api'
vi.mock('../public/api', () => ({ publicRecruitmentApi: { detail: vi.fn() } }))
vi.mock('../../competition/moderation/api', () => ({ moderationApi: { publicDetail: vi.fn() } }))
beforeEach(() => vi.resetAllMocks())
it('binds visible offer and source by the same approved revision', async () => {
  const offer = { team: { scopeId: '21', competitionRevisionId: '31' } } as Awaited<
      ReturnType<typeof publicRecruitmentApi.detail>
    >,
    source = { revisionId: '31' } as Awaited<ReturnType<typeof moderationApi.publicDetail>>
  vi.mocked(publicRecruitmentApi.detail).mockResolvedValue(offer)
  vi.mocked(moderationApi.publicDetail).mockResolvedValue(source)
  expect(await loadOffer('11')).toEqual({ offer, source })
  expect(moderationApi.publicDetail).toHaveBeenCalledWith('21')
})
it('does not present mixed source and recruitment revisions as current consent', async () => {
  vi.mocked(publicRecruitmentApi.detail).mockResolvedValue({
    team: { scopeId: '21', competitionRevisionId: '31' },
  } as Awaited<ReturnType<typeof publicRecruitmentApi.detail>>)
  vi.mocked(moderationApi.publicDetail).mockResolvedValue({ revisionId: '32' } as Awaited<
    ReturnType<typeof moderationApi.publicDetail>
  >)
  await expect(loadOffer('11')).rejects.toMatchObject({ status: 409 })
})

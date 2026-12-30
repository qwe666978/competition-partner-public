import { ApiError } from '../../../api/http'
import { publicRecruitmentApi } from '../public/api'
import { moderationApi } from '../../competition/moderation/api'
export async function loadOffer(id: string) {
  const offer = await publicRecruitmentApi.detail(id)
  const source = await moderationApi.publicDetail(offer.team.scopeId)
  if (source.revisionId !== offer.team.competitionRevisionId)
    throw new ApiError(409, {
      code: 'SOURCE_CHANGED',
      message: '赛事版本已变化，请重新读取招募并核对资格',
    })
  return { offer, source }
}

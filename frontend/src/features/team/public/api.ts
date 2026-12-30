import { http } from '../../../api/http'
import type { PublicRecruitmentDetail, PublicRecruitmentPage } from './types'
import type { RecruitmentFilters } from './search'
function listParams(page: number, filters?: Partial<RecruitmentFilters>) {
  return {
    page,
    size: 20,
    ...(filters?.q ? { q: filters.q } : {}),
    ...(filters?.positionQ ? { positionQ: filters.positionQ } : {}),
    ...(filters?.skillId ? { skillId: filters.skillId } : {}),
    ...(filters?.vacancyOnly ? { vacancyOnly: filters.vacancyOnly } : {}),
    ...(filters?.categoryCode ? { categoryCode: filters.categoryCode } : {}),
    ...(filters?.cooperationMode ? { cooperationMode: filters.cooperationMode } : {}),
    ...(filters?.sort ? { sort: filters.sort } : {}),
  }
}
export const publicRecruitmentApi = {
  async discover(
    page: number,
    filters?: Partial<RecruitmentFilters>,
  ): Promise<PublicRecruitmentPage> {
    return (
      await http.get('/teams', {
        params: listParams(page, filters),
      })
    ).data.data
  },
  async list(
    scope: string,
    page: number,
    filters?: Partial<RecruitmentFilters>,
  ): Promise<PublicRecruitmentPage> {
    return (
      await http.get(`/competitions/${encodeURIComponent(scope)}/teams`, {
        params: listParams(page, filters),
      })
    ).data.data
  },
  async detail(id: string): Promise<PublicRecruitmentDetail> {
    return (await http.get(`/teams/${encodeURIComponent(id)}`)).data.data
  },
}

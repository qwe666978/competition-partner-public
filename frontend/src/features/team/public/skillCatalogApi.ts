import { http } from '../../../api/http'
export interface RecruitmentSkill {
  id: string
  domain: string
  code: string
  name: string
}
export const skillCatalogApi = {
  async list(): Promise<RecruitmentSkill[]> {
    return (await http.get('/recruitment-skills')).data.data
  },
}

import { http } from '../../../api/http'
import type { CompetitionCategory } from '../../competition/drafts/types'
export const categoryCatalogApi = {
  async list(): Promise<CompetitionCategory[]> {
    return (await http.get('/competition-categories')).data.data
  },
}

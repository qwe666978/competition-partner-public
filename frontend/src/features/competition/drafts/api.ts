import { http } from '../../../api/http'
import type {
  CompetitionCategory,
  CompetitionDraft,
  DraftContent,
  DraftCreate,
  DraftPage,
} from './types'

export const draftApi = {
  async categories(): Promise<CompetitionCategory[]> {
    return (await http.get<{ data: CompetitionCategory[] }>('/competition-categories')).data.data
  },
  async list(page = 1): Promise<DraftPage> {
    return (
      await http.get<{ data: DraftPage }>('/me/competition-drafts', { params: { page, size: 20 } })
    ).data.data
  },
  async read(id: string): Promise<CompetitionDraft> {
    return (
      await http.get<{ data: CompetitionDraft }>(`/me/competition-drafts/${encodeURIComponent(id)}`)
    ).data.data
  },
  async create(body: DraftCreate): Promise<CompetitionDraft> {
    return (await http.post<{ data: CompetitionDraft }>('/me/competition-drafts', body)).data.data
  },
  async update(
    id: string,
    expectedVersion: number,
    content: DraftContent,
  ): Promise<CompetitionDraft> {
    return (
      await http.put<{ data: CompetitionDraft }>(
        `/me/competition-drafts/${encodeURIComponent(id)}`,
        { expectedVersion, content },
      )
    ).data.data
  },
}

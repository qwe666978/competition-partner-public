import { ApiError, http } from '../../api/http'
import { experienceApi } from './api'
import { eventLinkApi } from './event-link-api'
import type { EventView } from './event-link-model'
import {
  candidateFields,
  validCandidate,
  validView,
  viewFields,
  type TeamCandidates,
  type TeamLinkChange,
  type TeamLinkView,
} from './team-link-model'
const base = (id: string) => `/me/experiences/${encodeURIComponent(id)}`
const invalid = () =>
  new ApiError(502, {
    code: 'EXPERIENCE_LINK_CONTRACT_INVALID',
    message: '团队关联资料无法完整核对，请重新读取。',
  })
export const teamLinkApi = {
  async read(id: string, version?: number) {
    const v: unknown = (
      await http.get<{ data: unknown }>(
        base(id) + (version === undefined ? '/team-link' : `/revisions/${version}/team-link`),
      )
    ).data.data
    if (!validView(v, id, version)) throw invalid()
    return viewFields(v)
  },
  async candidates(id: string, page = 1): Promise<TeamCandidates> {
    const v = (
      await http.get<{ data: TeamCandidates }>(base(id) + '/team-link-candidates', {
        params: { page, size: 20 },
      })
    ).data.data
    if (
      !v ||
      v.page !== page ||
      v.size !== 20 ||
      !Number.isSafeInteger(v.total) ||
      v.total < 0 ||
      !Array.isArray(v.items) ||
      v.items.length !== Math.min(20, Math.max(0, v.total - (page - 1) * 20)) ||
      !v.items.every(validCandidate) ||
      new Set(v.items.map((x) => x.membershipId)).size !== v.items.length
    )
      throw invalid()
    return { items: v.items.map(candidateFields), total: v.total, page, size: 20 }
  },
  async context(
    id: string,
    page = 1,
    version?: number,
  ): Promise<{
    view: TeamLinkView
    candidates: TeamCandidates | null
    otherEvent: EventView | null
  }> {
    if (version !== undefined)
      return { view: await teamLinkApi.read(id, version), candidates: null, otherEvent: null }
    const detail = await experienceApi.detail(id),
      view = await teamLinkApi.read(id),
      otherEvent = await eventLinkApi.read(id)
    if (otherEvent.version !== view.version || (otherEvent.association && view.association))
      throw invalid()
    const candidates = otherEvent.association ? null : await teamLinkApi.candidates(id, page)
    if (
      detail.version !== view.version ||
      candidates?.items.some((x) => x.categoryCode !== detail.categoryCode)
    )
      throw invalid()
    return { view, candidates, otherEvent }
  },
  async change(id: string, body: TeamLinkChange, key: string): Promise<TeamLinkView> {
    const v: unknown = (
      await http.post<{ data: unknown }>(base(id) + '/team-link', body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
    if (
      !validView(v, id, body.expectedVersion + 1) ||
      (body.action === 'UNLINK'
        ? v.association !== null
        : v.association?.membershipId !== body.membershipId)
    )
      throw invalid()
    return viewFields(v)
  },
}

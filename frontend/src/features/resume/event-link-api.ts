import { ApiError, http } from '../../api/http'
import { experienceApi } from './api'
import {
  validView as validTeamView,
  viewFields as teamFields,
  type TeamLinkView,
} from './team-link-model'
import {
  eventFields,
  eventViewFields,
  validEventCandidate,
  validEventView,
  type EventCandidates,
  type EventChange,
} from './event-link-model'
const base = (id: string) => `/me/experiences/${encodeURIComponent(id)}`
const invalid = () =>
  new ApiError(502, {
    code: 'EXPERIENCE_EVENT_CONTRACT_INVALID',
    message: '赛事引用资料或关联类型无法完整核对，请重新读取。',
  })
export const eventLinkApi = {
  async read(id: string, version?: number) {
    const v: unknown = (
      await http.get<{ data: unknown }>(
        base(id) + (version === undefined ? '/event-link' : `/revisions/${version}/event-link`),
      )
    ).data.data
    if (!validEventView(v, id, version)) throw invalid()
    return eventViewFields(v)
  },
  async candidates(id: string, page = 1, q = ''): Promise<EventCandidates> {
    const v = (
      await http.get<{ data: EventCandidates }>(base(id) + '/event-link-candidates', {
        params: { page, size: 20, q },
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
      !v.items.every(validEventCandidate) ||
      new Set(v.items.map((x) => x.scopeId)).size !== v.items.length
    )
      throw invalid()
    return { items: v.items.map(eventFields), total: v.total, page, size: 20 }
  },
  async context(id: string, page = 1, q = '', version?: number) {
    if (version !== undefined)
      return {
        view: await eventLinkApi.read(id, version),
        candidates: null,
        otherTeam: null as TeamLinkView | null,
      }
    const detail = await experienceApi.detail(id),
      view = await eventLinkApi.read(id)
    const raw: unknown = (await http.get<{ data: unknown }>(base(id) + '/team-link')).data.data
    if (
      !validTeamView(raw, id, view.version) ||
      detail.version !== view.version ||
      (raw.association && view.association)
    )
      throw invalid()
    const otherTeam = teamFields(raw),
      candidates = otherTeam.association ? null : await eventLinkApi.candidates(id, page, q)
    if (candidates?.items.some((x) => x.categoryCode !== detail.categoryCode)) throw invalid()
    return { view, candidates, otherTeam }
  },
  async change(id: string, body: EventChange, key: string) {
    const v: unknown = (
      await http.post<{ data: unknown }>(base(id) + '/event-link', body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
    if (
      !validEventView(v, id, body.expectedVersion + 1) ||
      (body.action === 'UNLINK'
        ? v.association !== null
        : v.association?.scopeId !== body.scopeId ||
          v.association.competitionRevisionId !== body.expectedCompetitionRevisionId)
    )
      throw invalid()
    return eventViewFields(v)
  },
}

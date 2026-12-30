import { ApiError, http } from '../../api/http'
import { experienceApi } from './api'
import {
  awardFields,
  awardViewFields,
  validAwardView,
  type Award,
  type AwardAdd,
} from './award-model'
const base = (id: string) => `/me/experiences/${encodeURIComponent(id)}`
const invalid = () =>
  new ApiError(502, {
    code: 'EXPERIENCE_AWARD_CONTRACT_INVALID',
    message: '奖项版本或保存回执无法完整核对，请重新读取。',
  })
export const awardApi = {
  async read(id: string, version?: number) {
    const v: unknown = (
      await http.get<{ data: unknown }>(
        base(id) + (version === undefined ? '/awards' : `/revisions/${version}/awards`),
      )
    ).data.data
    if (!validAwardView(v, id, version)) throw invalid()
    return awardViewFields(v)
  },
  async context(id: string, version?: number) {
    if (version !== undefined) return awardApi.read(id, version)
    const detail = await experienceApi.detail(id),
      view = await awardApi.read(id)
    if (detail.version !== view.version) throw invalid()
    return view
  },
  async editContext(id: string, awardId: string) {
    const view = await awardApi.context(id)
    const selected = view.awards.find((a) => a.awardId === awardId)
    if (!selected)
      throw new ApiError(404, {
        code: 'EXPERIENCE_AWARD_NOT_FOUND',
        message: '未找到可访问的奖项。',
      })
    return { view, selected }
  },
  async update(id: string, awardId: string, body: AwardAdd, key: string, previous: Award[]) {
    const v: unknown = (
      await http.patch<{ data: unknown }>(
        base(id) + '/awards/' + encodeURIComponent(awardId),
        body,
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
    if (
      !validAwardView(v, id, body.expectedVersion + 1) ||
      v.awards.length !== previous.length ||
      !previous.some((a) => a.awardId === awardId)
    )
      throw invalid()
    for (const old of previous) {
      const copy = v.awards.find((a) => a.awardId === old.awardId)
      const expected =
        old.awardId === awardId
          ? { ...old, name: body.name, levelText: body.levelText, awardedOn: body.awardedOn }
          : old
      if (!copy || JSON.stringify(awardFields(copy)) !== JSON.stringify(awardFields(expected)))
        throw invalid()
    }
    return awardViewFields(v)
  },
  async remove(
    id: string,
    awardId: string,
    body: { expectedVersion: number },
    key: string,
    previous: Award[],
  ) {
    const v: unknown = (
      await http.post<{ data: unknown }>(
        base(id) + '/awards/' + encodeURIComponent(awardId) + '/remove',
        body,
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
    if (
      !validAwardView(v, id, body.expectedVersion + 1) ||
      !previous.some((a) => a.awardId === awardId) ||
      v.awards.length !== previous.length - 1 ||
      v.awards.some((a) => a.awardId === awardId)
    )
      throw invalid()
    for (const old of previous.filter((a) => a.awardId !== awardId)) {
      const copy = v.awards.find((a) => a.awardId === old.awardId)
      if (!copy || JSON.stringify(awardFields(copy)) !== JSON.stringify(awardFields(old)))
        throw invalid()
    }
    return awardViewFields(v)
  },
  async add(id: string, body: AwardAdd, key: string, previous: Award[]) {
    const v: unknown = (
      await http.post<{ data: unknown }>(base(id) + '/awards', body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
    if (!validAwardView(v, id, body.expectedVersion + 1) || v.awards.length !== previous.length + 1)
      throw invalid()
    for (const old of previous) {
      const copy = v.awards.find((a) => a.awardId === old.awardId)
      if (!copy || JSON.stringify(awardFields(copy)) !== JSON.stringify(awardFields(old)))
        throw invalid()
    }
    const added = v.awards.filter((a) => !previous.some((p) => p.awardId === a.awardId))
    if (
      added.length !== 1 ||
      added[0]!.name !== body.name ||
      added[0]!.levelText !== body.levelText ||
      added[0]!.awardedOn !== body.awardedOn
    )
      throw invalid()
    return awardViewFields(v)
  },
}

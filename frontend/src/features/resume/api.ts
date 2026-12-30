import { ApiError, http } from '../../api/http'
import {
  validExperience,
  validRevision,
  normalized,
  project,
  type ExperienceInput,
  type ExperiencePage,
  type ExperienceUpdate,
  type ExperienceHistory,
} from './model'
const invalid = () =>
  new ApiError(502, {
    code: 'EXPERIENCE_CONTRACT_INVALID',
    message: '经历资料无法完整核对，请重新读取。',
  })
export const experienceApi = {
  async update(id: string, body: ExperienceUpdate, key: string) {
    const v: unknown = (
      await http.patch<{ data: unknown }>(`/me/experiences/${encodeURIComponent(id)}`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
    if (
      !validExperience(v) ||
      v.id !== id ||
      v.version !== body.expectedVersion + 1 ||
      (Object.keys(body.content) as (keyof ExperienceInput)[]).some((k) => v[k] !== body.content[k])
    )
      throw invalid()
    return project(v)
  },
  async history(id: string, page = 1, size = 20): Promise<ExperienceHistory> {
    const v = (
      await http.get<{ data: ExperienceHistory }>(
        `/me/experiences/${encodeURIComponent(id)}/revisions`,
        { params: { page, size } },
      )
    ).data.data
    if (
      !v ||
      v.page !== page ||
      v.size !== size ||
      !Number.isSafeInteger(v.total) ||
      v.total < 1 ||
      !Array.isArray(v.items) ||
      v.items.length !== Math.min(size, Math.max(0, v.total - (page - 1) * size)) ||
      !v.items.every((x, i) => validRevision(x) && x.version === v.total - (page - 1) * size - i)
    )
      throw invalid()
    return {
      total: v.total,
      page,
      size,
      items: v.items.map((x) => ({
        ...normalized(x),
        version: x.version,
        sourceType: x.sourceType,
        recordedAt: x.recordedAt,
      })),
    }
  },
  async list(page = 1, size = 20): Promise<ExperiencePage> {
    const v = (
      await http.get<{ data: ExperiencePage }>('/me/experiences', { params: { page, size } })
    ).data.data
    if (
      !v ||
      v.page !== page ||
      v.size !== size ||
      !Number.isSafeInteger(v.total) ||
      v.total < 0 ||
      !Array.isArray(v.items) ||
      v.items.length > size ||
      !v.items.every(validExperience) ||
      new Set(v.items.map((x) => x.id)).size !== v.items.length ||
      v.items.length !== Math.min(size, Math.max(0, v.total - (page - 1) * size))
    )
      throw invalid()
    return { items: v.items.map(project), total: v.total, page, size }
  },
  async detail(id: string) {
    const v: unknown = (
      await http.get<{ data: unknown }>(`/me/experiences/${encodeURIComponent(id)}`)
    ).data.data
    if (!validExperience(v) || v.id !== id) throw invalid()
    return project(v)
  },
  async create(body: ExperienceInput, key: string) {
    const v: unknown = (
      await http.post<{ data: unknown }>('/me/experiences', body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
    if (
      !validExperience(v) ||
      v.version !== 1 ||
      (Object.keys(body) as (keyof ExperienceInput)[]).some((k) => v[k] !== body[k])
    )
      throw invalid()
    return project(v)
  },
}

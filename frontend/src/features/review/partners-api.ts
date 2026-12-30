import { ApiError, http } from '../../api/http'
import { validWindowId } from './window-api'
export interface PartnerPage {
  items: { userId: string }[]
  total: number
  page: number
  size: number
}
const invalid = () =>
  new ApiError(502, {
    code: 'PARTNER_CONTRACT_INVALID',
    message: '合作对象列表无法完整核对，请重新读取。',
  })
export function projectPartners(value: unknown, page: number, size: number): PartnerPage {
  const v = value as PartnerPage | null
  if (
    !v ||
    !Number.isSafeInteger(v.total) ||
    v.total < 0 ||
    v.page !== page ||
    v.size !== size ||
    !Array.isArray(v.items) ||
    v.items.length !== Math.min(size, Math.max(0, v.total - (page - 1) * size))
  )
    throw invalid()
  const items = v.items.map((item) => {
    if (!item || typeof item.userId !== 'string' || !validWindowId(item.userId)) throw invalid()
    return { userId: item.userId }
  })
  if (
    items.some(
      (item, index) => index > 0 && BigInt(items[index - 1]!.userId) >= BigInt(item.userId),
    )
  )
    throw invalid()
  return { items, total: v.total, page, size }
}
export interface PartnerPair {
  teamId: string
  userId: string
}

interface Directory {
  items: PartnerPair[]
  total: number
  page: number
  size: number
}
export const partnersApi = {
  async directory(page: number) {
    const size = 10
    const v = (
      await http.get<{ data: Directory }>('/me/cooperation-partners', { params: { page, size } })
    ).data.data
    if (
      !v ||
      !Number.isSafeInteger(v.total) ||
      v.total < 0 ||
      v.page !== page ||
      v.size !== size ||
      !Array.isArray(v.items) ||
      v.items.length !== Math.min(size, Math.max(0, v.total - (page - 1) * size))
    )
      throw invalid()
    const items = v.items.map((item) => {
      if (
        !item ||
        typeof item.teamId !== 'string' ||
        !validWindowId(item.teamId) ||
        typeof item.userId !== 'string' ||
        !validWindowId(item.userId)
      )
        throw invalid()
      return { teamId: item.teamId, userId: item.userId }
    })
    if (new Set(items.map((p) => p.teamId + ':' + p.userId)).size !== items.length) throw invalid()
    return { items, page, size, total: v.total }
  },
  async list(team: string, page = 1, size = 20) {
    if (
      !validWindowId(team) ||
      !Number.isSafeInteger(page) ||
      page < 1 ||
      page > 1000000 ||
      !Number.isSafeInteger(size) ||
      size < 1 ||
      size > 50
    )
      throw new ApiError(400, { code: 'INVALID_REQUEST', message: '合作对象链接或分页不正确。' })
    return projectPartners(
      (
        await http.get<{ data: unknown }>(`/me/teams/${team}/cooperation-partners`, {
          params: { page, size },
        })
      ).data.data,
      page,
      size,
    )
  },
}

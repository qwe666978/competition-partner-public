import { ApiError } from '../../api/http'

export const requestStatuses = {
  ALL: '全部',
  PENDING: '待处理（含截止已过）',
  OVERDUE: '截止已过、尚未结案',
  CLOSED: '已结案',
} as const
export type RequestStatus = keyof typeof requestStatuses
export function readRequestQuery(query: Record<string, unknown>): {
  page: number
  status: RequestStatus
} {
  const invalid = () =>
    new ApiError(400, { code: 'INVALID_REQUEST', message: '记录筛选网址不正确，请重置条件。' })
  if (Object.keys(query).some((key) => !['page', 'status'].includes(key))) throw invalid()
  const page = query.page ?? '1',
    status = query.status ?? 'ALL'
  if (typeof page !== 'string' || !/^[1-9]\d*$/.test(page) || Number(page) > 2147483647)
    throw invalid()
  if (typeof status !== 'string' || !Object.hasOwn(requestStatuses, status)) throw invalid()
  // A present bare query parameter is null, not an omitted default.
  if (query.page === null || query.status === null) throw invalid()
  return { page: Number(page), status: status as RequestStatus }
}
export function requestQuery(page: number, status: RequestStatus): Record<string, string> {
  return { ...(status === 'ALL' ? {} : { status }), ...(page === 1 ? {} : { page: String(page) }) }
}

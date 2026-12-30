import { ApiError } from '../../../api/http'
import { readRequestQuery, requestQuery, type RequestStatus } from '../requestFilters'

export const invitationDirections = {
  ALL: '全部本人可访问',
  RECEIVED: '收到的',
  SENT: '我发起的',
  MANAGED: '当前由我管理的',
} as const
export type InvitationDirection = keyof typeof invitationDirections
export function readInvitationQuery(query: Record<string, unknown>) {
  const { direction = 'ALL', ...rest } = query
  if (typeof direction !== 'string' || !Object.hasOwn(invitationDirections, direction))
    throw new ApiError(400, { code: 'INVALID_REQUEST', message: '邀请方向不正确，请重置条件。' })
  return { ...readRequestQuery(rest), direction: direction as InvitationDirection }
}
export function invitationQuery(
  page: number,
  status: RequestStatus,
  direction: InvitationDirection,
) {
  return { ...requestQuery(page, status), ...(direction === 'ALL' ? {} : { direction }) }
}

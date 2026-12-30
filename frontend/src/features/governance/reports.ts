import { isId } from '../../api/id'

export { isId }
export const kinds = {
  USER: '用户',
  TEAM: '团队招募',
  COMPETITION: '赛事',
  REVIEW: '合作评价',
  PUBLIC_RESUME: '公开履历',
} as const
export type Kind = keyof typeof kinds
export const outcomes = {
  NO_ACTION: '无需进一步处理',
  FOLLOW_UP: '需跟进处理',
  INSUFFICIENT: '暂缺判断依据',
} as const
export type Outcome = keyof typeof outcomes
export const states = { PENDING: '待领取', CLAIMED: '处理中', DECIDED: '已结案' }
export interface Ticket {
  id: string
  kind: Kind
  createdAt: string
  state: keyof typeof states
}
export interface Report extends Omit<Ticket, 'state'> {
  reference: string
  teamId: string | null
  reason: string
}
export interface ReportHistory extends Report {
  state: keyof typeof states
  outcome: Outcome | null
  explanation: string | null
  decidedAt: string | null
}
export const fields: Record<Kind, string> = {
  USER: '站内用户编号',
  TEAM: '团队编号',
  COMPETITION: '赛事编号',
  REVIEW: '评价作者编号',
  PUBLIC_RESUME: '公开履历标识',
}
export function validReference(kind: Kind, value: string) {
  return kind === 'PUBLIC_RESUME'
    ? /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(value)
    : isId(value)
}

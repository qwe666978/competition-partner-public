export interface AccountRequest {
  requestId: string
  userId: string
  changeType: 'DEACTIVATE' | 'CLOSE'
  state: 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'CANCELLED'
  createdAt: string
  handledAt: string | null
  explanation: string | null
}
export interface AccountAction {
  userId: string
  actorId: string
  previousStatus: string
  newStatus: 'ACTIVE' | 'DISABLED' | 'CLOSING'
  reason: string
  requestId: string
  createdAt: string
}
export const types = { DEACTIVATE: '停用账号', CLOSE: '申请注销' }
export const states = {
  PENDING: '待处理',
  ACCEPTED: '已受理',
  REJECTED: '未受理',
  CANCELLED: '已取消',
}
export const statusLabels = { ACTIVE: '恢复登录', DISABLED: '已停用', CLOSING: '注销处理中' }

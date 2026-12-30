// Keep the same key while retrying the same uncertain write. Never store credentials or requests on disk.
export function actionKeys() {
  const keys = new Map<string, string>()
  return {
    forRequest(operation: string, target: string, body: unknown) {
      const fingerprint = JSON.stringify([operation, target, body])
      let key = keys.get(fingerprint)
      if (!key) {
        key = crypto.randomUUID()
        keys.set(fingerprint, key)
      }
      return key
    },
    clear() {
      keys.clear()
    },
  }
}
export const reviewLabel = (status: string) =>
  ({
    DRAFT: '草稿',
    PENDING: '待审核',
    APPROVED: '审核通过',
    REJECTED: '已驳回',
    WITHDRAWN: '已撤回',
  })[status] ?? '状态待确认'
export const publicationLabel = (status: string) =>
  ({ UNPUBLISHED: '未公开', PUBLISHED: '已公开', SUSPENDED: '暂停公开', ARCHIVED: '已归档' })[
    status
  ] ?? '状态待确认'
export const reviewEventLabel = (action: string) =>
  ({
    SUBMITTED: '提交审核',
    CLAIMED: '领取审核任务',
    APPROVED: '审核通过并公开',
    REJECTED: '驳回此版本',
    WITHDRAWN: '撤回审核',
    REVISION_CREATED: '创建新修订',
  })[action] ?? '处理记录'
export const formatTime = (value: string | null) =>
  value ? new Date(value).toLocaleString('zh-CN', { hour12: false, timeZoneName: 'short' }) : '未知'
function reminderTarget(value: string) {
  const target =
    /^\/(?:competitions\/([1-9]\d{0,15})|account\/recommendations\?categoryCode=(?:ACADEMIC|TECHNOLOGY|ENTREPRENEURSHIP|ARTS|SPORTS|ESPORTS)&scopeId=([1-9]\d{0,15})|account\/teams\/([1-9]\d{0,15})\/reviews\/([1-9]\d{0,15})\/eligibility)$/.exec(
      value,
    )
  return target &&
    target[0] === value &&
    target.slice(1).every((id) => id === undefined || Number.isSafeInteger(Number(id)))
    ? value
    : null
}
// Notifications only navigate to known object routes. Do not trust an arbitrary target URL.
export function notificationTarget(value: unknown): string | null {
  if (typeof value !== 'string') return null
  if (reminderTarget(value)) return value
  const appeal =
    /^\/account\/teams\/([1-9]\d{0,15})\/(?:received-reviews\/([1-9]\d{0,15})\/appeal\/decision|reviews\/([1-9]\d{0,15})\/appeal-decision)$/.exec(
      value,
    )
  if (
    appeal &&
    appeal[0] === value &&
    Number.isSafeInteger(Number(appeal[1])) &&
    Number.isSafeInteger(Number(appeal[2] ?? appeal[3]))
  )
    return value
  const evidence =
    /^\/account\/experiences\/[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\/revisions\/([1-9]\d{0,15})\/evidence-reviews\/[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.exec(
      value,
    )
  if (evidence && Number.isSafeInteger(Number(evidence[1]))) return value
  return /^\/(?:account\/competition-drafts|account\/competition-leads|account\/team-applications|admin\/competition-submissions)\/[1-9]\d*$/.test(
    value,
  ) || /^\/account\/teams\/[1-9]\d*\/(?:submissions|applications)\/[1-9]\d*$/.test(value)
    ? value
    : null
}

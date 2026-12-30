import type { MigrationContext, MigrationRequest } from './types'

const blockers: Record<string, string> = {
  TEAM_INACTIVE: '团队已结束，不能迁移来源。',
  PENDING_RECRUITMENT_REVIEW: '仍有旧版待审招募，请先到提交记录撤回。',
  SOURCE_NOT_PUBLIC: '当前没有可公开的已审赛事来源，请等待赛事复核。',
  SOURCE_UNCHANGED: '工作稿已绑定当前已审来源，无需迁移。',
  ENTRY_MODE_NOT_TEAM: '新版不是团队赛，不能迁移；现有成员保留。',
  TEAM_LIMITS_UNKNOWN: '新版人数规则尚未明确，不能迁移。',
  MEMBERS_EXCEED_LIMIT: '现有成员超过新版人数上限，不能迁移，也不会自动移除成员。',
  REGISTRATION_DEADLINE_UNKNOWN: '新版报名截止尚未明确，不能迁移。',
  REGISTRATION_CLOSED: '已到新版报名截止时间，不能迁移。',
  REGISTRATION_SUSPENDED: '赛事报名暂停，不能迁移。',
  EVENT_UNAVAILABLE: '赛事已结束或取消，不能迁移。',
}
const adjustments: Record<string, string> = {
  CAPACITY_ADJUSTMENT_REQUIRED: '迁移后需按新版人数范围修改草稿容量和岗位目标，不会自动调整。',
  DEADLINE_ADJUSTMENT_REQUIRED: '迁移后需修改草稿招募截止，不会自动修改时间。',
}
export const blockerLabel = (code: string) =>
  Object.hasOwn(blockers, code) ? blockers[code]! : '存在未识别的迁移限制，请重新预检。'
export const adjustmentLabel = (code: string) =>
  Object.hasOwn(adjustments, code) ? adjustments[code]! : '存在未识别的草稿调整要求。'
const numericId = (value: string) => {
  const number = Number(value)
  return /^[1-9]\d*$/.test(value) && Number.isSafeInteger(number) ? number : null
}
const sameTime = (a: string | null, b: string | null) =>
  a === null && b === null
    ? true
    : !!a && !!b && Number.isFinite(Date.parse(a)) && Date.parse(a) === Date.parse(b)

/** Separate HTTP reads may straddle an update; never combine mismatched snapshots into a command. */
export function consistentContext(context: MigrationContext) {
  const { team, preview, source } = context
  const target = preview.latestPublicSource
  return (
    team.id === preview.teamId &&
    team.version === preview.teamVersion &&
    team.competitionRevisionId === preview.boundRevisionId &&
    team.memberCount === preview.memberCount &&
    (!target ||
      (!!source &&
        source.id === team.scopeId &&
        source.revisionId === target.revisionId &&
        source.content.entryMode === target.entryMode &&
        source.content.minMembers === target.minMembers &&
        source.content.maxMembers === target.maxMembers &&
        sameTime(source.content.registrationClosesAt, target.registrationClosesAt) &&
        source.content.registrationSuspension === target.registrationSuspension &&
        source.content.eventProgress === target.eventProgress))
  )
}
export function migrationReady(context: MigrationContext) {
  const { team, preview } = context
  const target = preview.latestPublicSource
  return (
    consistentContext(context) &&
    team.lifecycle === 'ACTIVE' &&
    ['OPEN', 'CLOSED'].includes(team.recruitmentStatus) &&
    Number.isSafeInteger(team.version) &&
    team.version > 0 &&
    Number.isSafeInteger(team.memberCount) &&
    team.memberCount > 0 &&
    preview.automaticChecksPassed === true &&
    Array.isArray(preview.blockers) &&
    preview.blockers.length === 0 &&
    Array.isArray(preview.draftAdjustments) &&
    preview.draftAdjustments.every((code) => Object.hasOwn(adjustments, code)) &&
    !!target &&
    target.revisionId !== preview.boundRevisionId &&
    numericId(preview.boundRevisionId) !== null &&
    numericId(target.revisionId) !== null
  )
}
export function migrationRequest(context: MigrationContext, reason: string): MigrationRequest {
  if (!migrationReady(context) || !reason.trim() || reason.trim().length > 800)
    throw new Error('请重新预检并填写不超过800字的迁移原因。')
  return {
    expectedVersion: context.preview.teamVersion,
    expectedBoundRevisionId: numericId(context.preview.boundRevisionId)!,
    targetCompetitionRevisionId: numericId(context.preview.latestPublicSource!.revisionId)!,
    reason: reason.trim(),
    confirmed: true,
    eligibilityAcknowledged: true,
  }
}

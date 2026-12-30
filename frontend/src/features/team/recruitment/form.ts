import type { RecruitmentDraft, RecruitmentSave } from './api'
import type { PublicCompetition } from '../../competition/moderation/types'
import type { ProfileOptions } from '../../user/matching-profile/types'
export interface SkillForm {
  skillId: string
  requiredLevel: number
  importance: number
  hardRequired: boolean
}
export interface PositionForm {
  code: string
  title: string
  targetCount: number
  requirementsText: string
  skills: SkillForm[]
}
export interface RecruitmentForm {
  name: string
  goal: string
  capacity: number
  deadline: string
  cooperationMode: string
  cityText: string
  captainPositionCode: string
  positions: PositionForm[]
  omittedPositions: PositionForm[]
}
export const emptyForm = (): RecruitmentForm => ({
  name: '',
  goal: '',
  capacity: 1,
  deadline: '',
  cooperationMode: '',
  cityText: '',
  captainPositionCode: '',
  positions: [],
  omittedPositions: [],
})
export function localTime(iso: string) {
  const d = new Date(iso),
    pad = (v: number) => String(v).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}
export function fromDraft(d: RecruitmentDraft): RecruitmentForm {
  return {
    name: d.team.name,
    goal: d.team.goal,
    capacity: d.team.capacity,
    deadline: localTime(d.team.recruitmentDeadline),
    cooperationMode: d.cooperationMode ?? '',
    cityText: d.cityText ?? '',
    captainPositionCode: d.captainPositionCode ?? '',
    positions: d.positions.map(positionForm),
    omittedPositions: (d.omittedPositions ?? []).map(positionForm),
  }
}
function positionForm(p: RecruitmentDraft['positions'][number]): PositionForm {
  return {
    code: p.code,
    title: p.title,
    targetCount: p.targetCount,
    requirementsText: p.requirementsText ?? '',
    skills: p.skills.map((s) => ({ ...s, skillId: String(s.skillId) })),
  }
}
export function baselinePositions(d: RecruitmentDraft): RecruitmentDraft['positions'] {
  return [...d.positions, ...(d.omittedPositions ?? [])]
}
/** Baseline counts stay outside editable fields. New, unsaved positions have no assigned members. */
export function positionMemberCount(
  positions: RecruitmentDraft['positions'],
  code: string,
): number | null {
  const matches = positions.filter((p) => p.code === code)
  if (matches.length > 1) return null
  const original = matches[0]
  if (!original) return 0
  return Number.isSafeInteger(original.memberCount) && original.memberCount >= 0
    ? original.memberCount
    : null
}
export function canSave(d: RecruitmentDraft, source: PublicCompetition | null) {
  return (
    !!source &&
    d.team.lifecycle === 'ACTIVE' &&
    d.team.reviewStatus === 'DRAFT' &&
    Number.isSafeInteger(d.team.memberCount) &&
    d.team.memberCount > 0 &&
    source.revisionId === d.team.competitionRevisionId &&
    source.content.entryMode === 'TEAM' &&
    source.content.registrationClosesAt != null &&
    new Date(source.content.registrationClosesAt).getTime() > Date.now() &&
    source.content.registrationSuspension !== 'SUSPENDED' &&
    !['ENDED', 'CANCELLED'].includes(source.content.eventProgress ?? '')
  )
}
export function buildSave(
  f: RecruitmentForm,
  d: RecruitmentDraft,
  source: PublicCompetition,
  options: ProfileOptions,
  acknowledged: boolean,
): RecruitmentSave {
  const fail = (message: string): never => {
    throw new Error(message)
  }
  if (!canSave(d, source)) fail('团队或关联赛事当前不支持保存，请重新读取。')
  if (!acknowledged) fail('请阅读资格说明并明确确认。')
  const revision = Number(source.revisionId)
  if (!Number.isSafeInteger(revision) || revision < 1 || !Number.isSafeInteger(d.team.version))
    fail('版本编号无法安全处理，请联系维护者。')
  if (!f.name.trim() || f.name.length > 100 || !f.goal.trim() || f.goal.length > 1000)
    fail('请填写团队名称和合作目标，并遵守长度限制。')
  if (
    !Number.isInteger(f.capacity) ||
    f.capacity < (source.content.minMembers ?? 1) ||
    f.capacity > (source.content.maxMembers ?? 100)
  )
    fail('容量必须符合赛事人数范围，且包含队长。')
  if (f.capacity < d.team.memberCount) fail('团队容量不能低于当前有效成员数，请保留现有成员。')
  const date = new Date(f.deadline)
  if (
    !f.deadline ||
    !Number.isFinite(date.getTime()) ||
    date.getTime() <= Date.now() ||
    date.getTime() > new Date(source.content.registrationClosesAt!).getTime()
  )
    fail('招募截止须在未来且不晚于报名截止。')
  if (
    !['ONLINE', 'OFFLINE', 'HYBRID'].includes(f.cooperationMode) ||
    f.cityText.length > 100 ||
    (f.cooperationMode !== 'ONLINE' && !f.cityText.trim())
  )
    fail('请选择合作方式；线下或混合合作须填写粗粒度城市。')
  if (f.positions.length < 1 || f.positions.length > 20) fail('请设置1至20个岗位。')
  const baseline = baselinePositions(d)
  for (const original of baseline) {
    const occupied = positionMemberCount(baseline, original.code)
    if (occupied === null)
      throw new Error('岗位占用信息缺失或异常，请重新读取草稿，不能按零人保存。')
    if (occupied > 0 && !f.positions.some((p) => p.code === original.code))
      fail('已有有效成员的岗位必须保留；已停用岗位请先恢复，不能通过编辑移除成员。')
  }
  const codes = new Set<string>()
  let total = 0
  const positions = f.positions.map((p) => {
    if (
      !/^[A-Za-z0-9_-]{1,40}$/.test(p.code) ||
      codes.has(p.code) ||
      !p.title.trim() ||
      p.title.length > 100 ||
      !Number.isInteger(p.targetCount) ||
      p.targetCount < 1 ||
      p.targetCount > 100 ||
      p.requirementsText.length > 1000 ||
      p.skills.length > 20
    )
      fail('请核对岗位名称、人数、要求和数量。')
    const occupied = positionMemberCount(baseline, p.code)
    if (occupied !== null && p.targetCount < occupied)
      fail(`岗位“${p.title.trim()}”目标人数不能低于读取时已占的 ${occupied} 人。`)
    codes.add(p.code)
    total += p.targetCount
    const ids = new Set<number>()
    const skills = p.skills.map((s) => {
      const id = Number(s.skillId)
      if (
        !Number.isSafeInteger(id) ||
        id < 1 ||
        !options.skills.some((x) => x.id === s.skillId) ||
        ids.has(id) ||
        !Number.isInteger(s.requiredLevel) ||
        s.requiredLevel < 1 ||
        s.requiredLevel > 5 ||
        !Number.isInteger(s.importance) ||
        s.importance < 1 ||
        s.importance > 10 ||
        typeof s.hardRequired !== 'boolean'
      )
        fail('技能须有效且不重复；等级1至5、重要度1至10。')
      ids.add(id)
      return { ...s, skillId: id }
    })
    return {
      code: p.code,
      title: p.title.trim(),
      targetCount: p.targetCount,
      requirementsText: p.requirementsText.trim() || null,
      skills,
    }
  })
  if (total !== f.capacity || !codes.has(f.captainPositionCode))
    fail('岗位人数总和须等于团队容量，并选择队长主岗位。')
  if (d.captainPositionCode && !codes.has(d.captainPositionCode)) fail('已关联队长的岗位需要保留。')
  if (d.team.memberCount > 1 && f.captainPositionCode !== d.captainPositionCode)
    fail('多人团队须保留当前队长主岗位，不能通过修订调整成员分配。')
  return {
    expectedVersion: d.team.version,
    content: {
      expectedCompetitionRevisionId: revision,
      name: f.name.trim(),
      goal: f.goal.trim(),
      capacity: f.capacity,
      recruitmentDeadline:
        f.deadline === localTime(d.team.recruitmentDeadline)
          ? d.team.recruitmentDeadline
          : date.toISOString(),
      eligibilityAcknowledged: true,
    },
    cooperationMode: f.cooperationMode,
    cityText: f.cityText.trim() || null,
    captainPositionCode: f.captainPositionCode,
    positions,
    ...(d.positions.some((p) => !codes.has(p.code))
      ? { omittedPositionCodes: d.positions.filter((p) => !codes.has(p.code)).map((p) => p.code) }
      : {}),
  }
}

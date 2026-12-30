import type { CompetitionCategory, DraftContent, DraftIdentity } from './types'

export const emptyIdentity = (): DraftIdentity => ({
  seriesName: '',
  organizer: '',
  editionCode: '',
  editionName: '',
  scopeCode: 'MAIN',
  scopeName: null,
})
export const emptyContent = (): DraftContent => ({
  title: '',
  categoryCode: '',
  summary: null,
  eligibilityText: null,
  entryMode: 'UNKNOWN',
  minMembers: null,
  maxMembers: null,
  locationMode: 'UNKNOWN',
  locationText: null,
  registrationOpensAt: null,
  registrationClosesAt: null,
  startsAt: null,
  endsAt: null,
  timeZone: 'Asia/Shanghai',
  announcementUrl: null,
  registrationUrl: null,
  sourceObservedAt: null,
  registrationSuspension: 'UNREPORTED',
  eventProgress: 'UNREPORTED',
})
const optional = (value: string | null) => value?.trim() || null
const count = (value: unknown) => (value === null || value === '' ? null : Number(value))

export function cleanContent(form: DraftContent): DraftContent {
  return {
    ...form,
    title: form.title.trim(),
    timeZone: form.timeZone.trim(),
    minMembers: count(form.minMembers),
    maxMembers: count(form.maxMembers),
    summary: optional(form.summary),
    eligibilityText: optional(form.eligibilityText),
    locationText: optional(form.locationText),
    registrationOpensAt: optional(form.registrationOpensAt),
    registrationClosesAt: optional(form.registrationClosesAt),
    startsAt: optional(form.startsAt),
    endsAt: optional(form.endsAt),
    announcementUrl: optional(form.announcementUrl),
    registrationUrl: optional(form.registrationUrl),
    sourceObservedAt: optional(form.sourceObservedAt),
  }
}
export function cleanIdentity(form: DraftIdentity): DraftIdentity {
  // Explicit projection: server IDs received on an edit page must never become request fields.
  return {
    seriesName: form.seriesName.trim(),
    organizer: form.organizer.trim(),
    editionCode: form.editionCode.trim(),
    editionName: form.editionName.trim(),
    scopeCode: form.scopeCode.trim(),
    scopeName: optional(form.scopeName),
  }
}
export function validateIdentity(form: DraftIdentity): string[] {
  const value = cleanIdentity(form)
  const errors: string[] = []
  if (!value.seriesName || value.seriesName.length > 160)
    errors.push('请填写1～160字的赛事系列名称')
  if (!value.organizer || value.organizer.length > 160) errors.push('请填写1～160字的主办方名称')
  if (!value.editionName || value.editionName.length > 100) errors.push('请填写1～100字的届次名称')
  for (const [label, code] of [
    ['届次', value.editionCode],
    ['赛道', value.scopeCode],
  ]) {
    if (!/^[A-Za-z0-9_-]{1,40}$/.test(code!))
      errors.push(`${label}代码须为1～40位字母、数字、下划线或短横线`)
  }
  if (value.scopeCode === 'MAIN' && value.scopeName) errors.push('无赛道时使用MAIN，赛道名称请留空')
  if (value.scopeCode !== 'MAIN' && !value.scopeName) errors.push('有赛道时请填写赛道名称')
  if ((value.scopeName?.length ?? 0) > 100) errors.push('赛道名称最多100字')
  return errors
}
function timestamp(value: string): number {
  const match = /^(\d{4})-(\d{2})-(\d{2})T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?(Z|[+-]\d{2}:\d{2})$/.exec(
    value,
  )
  if (!match) return NaN
  const year = Number(match[1]),
    month = Number(match[2]),
    day = Number(match[3])
  const calendar = new Date(0)
  calendar.setUTCFullYear(year, month - 1, day)
  if (
    calendar.getUTCFullYear() !== year ||
    calendar.getUTCMonth() !== month - 1 ||
    calendar.getUTCDate() !== day
  )
    return NaN
  return Date.parse(value)
}
export function validateContent(
  form: DraftContent,
  categories: CompetitionCategory[],
  now = Date.now(),
): string[] {
  const value = cleanContent(form)
  const errors: string[] = []
  if (!value.title || value.title.length > 160) errors.push('请填写1～160字的草稿标题')
  if (!categories.some((item) => item.code === value.categoryCode))
    errors.push('请选择服务器提供的竞赛分类')
  if (
    (value.summary?.length ?? 0) > 4000 ||
    (value.eligibilityText?.length ?? 0) > 2000 ||
    (value.locationText?.length ?? 0) > 200
  )
    errors.push('简介最多4000字，资格说明最多2000字，地点说明最多200字')
  if (value.entryMode === 'INDIVIDUAL' && (value.minMembers !== 1 || value.maxMembers !== 1))
    errors.push('个人赛人数须为1人')
  if (value.entryMode === 'UNKNOWN' && (value.minMembers !== null || value.maxMembers !== null))
    errors.push('人数未知时请留空')
  if (
    value.entryMode === 'TEAM' &&
    (!Number.isInteger(value.minMembers) ||
      !Number.isInteger(value.maxMembers) ||
      value.minMembers! < 1 ||
      value.maxMembers! > 100 ||
      value.minMembers! > value.maxMembers!)
  )
    errors.push('团队人数须为1～100之间的整数，最少不能大于最多')
  if (!value.timeZone || value.timeZone.length > 100)
    errors.push('请填写公告的IANA时区，例如Asia/Shanghai')
  for (const [label, date] of [
    ['报名开始', value.registrationOpensAt],
    ['报名截止', value.registrationClosesAt],
    ['赛事开始', value.startsAt],
    ['赛事结束', value.endsAt],
    ['查看来源', value.sourceObservedAt],
  ]) {
    if (date && !Number.isFinite(timestamp(date)))
      errors.push(`${label}时间须为真实日期并明确时区，例如2026-11-05T09:00:00+08:00`)
  }
  if (
    value.registrationOpensAt &&
    value.registrationClosesAt &&
    timestamp(value.registrationOpensAt) >= timestamp(value.registrationClosesAt)
  )
    errors.push('报名开始时间必须早于截止时间')
  if (value.startsAt && value.endsAt && timestamp(value.startsAt) >= timestamp(value.endsAt))
    errors.push('赛事开始时间必须早于结束时间')
  if (value.sourceObservedAt && timestamp(value.sourceObservedAt) > now)
    errors.push('查看来源时间不能是未来时间')
  for (const [label, url] of [
    ['官方公告', value.announcementUrl],
    ['官方报名', value.registrationUrl],
  ]) {
    if (!url) continue
    try {
      const parsed = new URL(url)
      if (
        url.length > 2048 ||
        !/^https?:\/\//i.test(url) ||
        !['http:', 'https:'].includes(parsed.protocol) ||
        parsed.username ||
        parsed.password ||
        /[\s\\]/.test(url)
      )
        errors.push(`${label}链接须为不含账号密码的HTTP(S)完整地址`)
    } catch {
      errors.push(`${label}链接格式不正确`)
    }
  }
  return errors
}

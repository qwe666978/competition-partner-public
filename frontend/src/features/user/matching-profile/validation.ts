import type { MatchingProfile, MatchingProfileForm } from './types'

export function toForm(profile: MatchingProfile): MatchingProfileForm {
  return {
    expectedVersion: profile.version,
    timeZone: profile.timeZone,
    cooperationMode: profile.cooperationMode,
    goals: [...profile.goals],
    cooperationPreferences: [...profile.cooperationPreferences],
    skills: profile.skills.map(({ skillId, level }) => ({ skillId, level })),
    availability: profile.availability.map((slot) => ({ ...slot })),
  }
}

export function validateMatchingProfile(form: MatchingProfileForm): string[] {
  const errors: string[] = []
  try {
    new Intl.DateTimeFormat('zh-CN', { timeZone: form.timeZone }).format()
  } catch {
    errors.push('请输入有效时区，例如 Asia/Shanghai。')
  }
  if (form.skills.length > 30) errors.push('最多保存 30 项技能。')
  if (form.skills.some((skill) => !skill.skillId)) errors.push('请选择技能，或移除未填写的技能行。')
  if (new Set(form.skills.map((skill) => skill.skillId)).size !== form.skills.length)
    errors.push('同一项技能只能填写一次。')
  if (form.availability.length > 28) errors.push('最多保存 28 段每周时间。')
  const slots = form.availability
  for (let i = 0; i < slots.length; i++) {
    const slot = slots[i]!
    if (slot.startMinute === null || slot.endMinute === null || slot.startMinute >= slot.endMinute)
      errors.push(`第 ${i + 1} 段时间需要填写开始与结束，结束须晚于开始。跨日请分成两段。`)
    if (slot.validFrom && slot.validTo && slot.validFrom > slot.validTo)
      errors.push(`第 ${i + 1} 段时间的有效开始日期不能晚于结束日期。`)
  }
  // Recurring-date overlap belongs to the server: intersecting date ranges may contain no shared weekday.
  return errors
}

export function formatMinute(value: number | null): string {
  if (value === null) return ''
  return `${String(Math.floor(value / 60)).padStart(2, '0')}:${String(value % 60).padStart(2, '0')}`
}
export function parseMinute(value: string): number | null {
  if (!/^\d{2}:\d{2}$/.test(value)) return null
  const [hour, minute] = value.split(':').map(Number)
  return hour! * 60 + minute!
}

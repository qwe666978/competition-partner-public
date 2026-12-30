export interface CodeOption {
  code: string
  label: string
}
export interface SkillOption {
  id: string
  domain: string
  code: string
  name: string
}
export interface ProfileOptions {
  domains: CodeOption[]
  levels: { value: number; label: string }[]
  cooperationModes: CodeOption[]
  goals: CodeOption[]
  cooperationPreferences: CodeOption[]
  skills: SkillOption[]
}
export interface Availability {
  weekday: number
  startMinute: number
  endMinute: number
  validFrom: string | null
  validTo: string | null
}
export interface MatchingProfile {
  version: number
  timeZone: string
  cooperationMode: string | null
  goals: string[]
  cooperationPreferences: string[]
  skills: {
    skillId: string
    domain: string
    code: string
    name: string
    level: number
    source: 'SELF_REPORTED'
  }[]
  availability: Availability[]
}
export interface EditableAvailability extends Omit<Availability, 'startMinute' | 'endMinute'> {
  startMinute: number | null
  endMinute: number | null
}
export interface MatchingProfileForm {
  expectedVersion: number
  timeZone: string
  cooperationMode: string | null
  goals: string[]
  cooperationPreferences: string[]
  skills: { skillId: string; level: number }[]
  availability: EditableAvailability[]
}
export interface MatchingProfileUpdate extends Omit<MatchingProfileForm, 'availability'> {
  availability: Availability[]
}

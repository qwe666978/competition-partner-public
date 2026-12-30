import { domains } from './model'
export interface EventCandidate {
  scopeId: string
  competitionRevisionId: string
  competitionTitle: string
  categoryCode: string
  editionName: string
  scopeName: string | null
}
export interface EventReference extends EventCandidate {
  linkedAt: string
  referenceType: 'USER_EVENT_REFERENCE'
}
export interface EventView {
  experienceId: string
  version: number
  association: EventReference | null
}
export interface EventCandidates {
  items: EventCandidate[]
  total: number
  page: number
  size: number
}
export interface EventChange {
  expectedVersion: number
  action: 'LINK' | 'UNLINK'
  scopeId: string | null
  expectedCompetitionRevisionId: string | null
}
const idValid = (v: unknown) =>
  typeof v === 'string' && /^[1-9][0-9]{0,18}$/.test(v) && BigInt(v) <= 9223372036854775807n
const text = (v: unknown, max: number) =>
  typeof v === 'string' && !!v.trim() && [...v].length <= max
export function validEventCandidate(v: unknown): v is EventCandidate {
  if (!v || typeof v !== 'object') return false
  const x = v as EventCandidate
  return (
    idValid(x.scopeId) &&
    idValid(x.competitionRevisionId) &&
    text(x.competitionTitle, 160) &&
    typeof x.categoryCode === 'string' &&
    Object.hasOwn(domains, x.categoryCode) &&
    text(x.editionName, 100) &&
    (x.scopeName === null || text(x.scopeName, 100))
  )
}
export function validEventView(v: unknown, id: string, version?: number): v is EventView {
  if (!v || typeof v !== 'object') return false
  const x = v as EventView
  return (
    x.experienceId === id &&
    Number.isSafeInteger(x.version) &&
    x.version >= 1 &&
    (version === undefined || x.version === version) &&
    (x.association === null ||
      (validEventCandidate(x.association) &&
        x.association.referenceType === 'USER_EVENT_REFERENCE' &&
        typeof x.association.linkedAt === 'string' &&
        /Z$/.test(x.association.linkedAt) &&
        Number.isFinite(Date.parse(x.association.linkedAt))))
  )
}
export const eventFields = (x: EventCandidate): EventCandidate => ({
  scopeId: x.scopeId,
  competitionRevisionId: x.competitionRevisionId,
  competitionTitle: x.competitionTitle,
  categoryCode: x.categoryCode,
  editionName: x.editionName,
  scopeName: x.scopeName,
})
export const eventViewFields = (x: EventView): EventView => ({
  experienceId: x.experienceId,
  version: x.version,
  association:
    x.association === null
      ? null
      : {
          ...eventFields(x.association),
          linkedAt: x.association.linkedAt,
          referenceType: 'USER_EVENT_REFERENCE',
        },
})

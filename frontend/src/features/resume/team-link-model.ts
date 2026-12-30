import { domains } from './model'
export interface TeamCandidate {
  membershipId: string
  teamId: string
  scopeId: string
  competitionRevisionId: string
  competitionTitle: string
  categoryCode: string
  joinedAt: string
  leftAtSnapshot: string | null
}
export interface TeamAssociation extends TeamCandidate {
  linkedAt: string
  sourceType: 'SITE_MEMBERSHIP'
}
export interface TeamLinkView {
  experienceId: string
  version: number
  association: TeamAssociation | null
}
export interface TeamCandidates {
  items: TeamCandidate[]
  total: number
  page: number
  size: number
}
export interface TeamLinkChange {
  expectedVersion: number
  action: 'LINK' | 'UNLINK'
  membershipId: string | null
}
const idValid = (v: unknown) =>
  typeof v === 'string' && /^[1-9][0-9]{0,18}$/.test(v) && BigInt(v) <= 9223372036854775807n
const timeValid = (v: unknown): v is string =>
  typeof v === 'string' && /Z$/.test(v) && Number.isFinite(Date.parse(v))
export function validCandidate(v: unknown): v is TeamCandidate {
  if (!v || typeof v !== 'object') return false
  const x = v as TeamCandidate
  return (
    [x.membershipId, x.teamId, x.scopeId, x.competitionRevisionId].every(idValid) &&
    typeof x.competitionTitle === 'string' &&
    !!x.competitionTitle.trim() &&
    [...x.competitionTitle].length <= 160 &&
    typeof x.categoryCode === 'string' &&
    Object.hasOwn(domains, x.categoryCode) &&
    timeValid(x.joinedAt) &&
    (x.leftAtSnapshot === null ||
      (timeValid(x.leftAtSnapshot) && Date.parse(x.leftAtSnapshot) >= Date.parse(x.joinedAt)))
  )
}
export function validView(v: unknown, id: string, version?: number): v is TeamLinkView {
  if (!v || typeof v !== 'object') return false
  const x = v as TeamLinkView
  return (
    x.experienceId === id &&
    Number.isSafeInteger(x.version) &&
    x.version >= 1 &&
    (version === undefined || x.version === version) &&
    (x.association === null ||
      (validCandidate(x.association) &&
        x.association.sourceType === 'SITE_MEMBERSHIP' &&
        timeValid(x.association.linkedAt)))
  )
}
export const candidateFields = (x: TeamCandidate): TeamCandidate => ({
  membershipId: x.membershipId,
  teamId: x.teamId,
  scopeId: x.scopeId,
  competitionRevisionId: x.competitionRevisionId,
  competitionTitle: x.competitionTitle,
  categoryCode: x.categoryCode,
  joinedAt: x.joinedAt,
  leftAtSnapshot: x.leftAtSnapshot,
})
export const viewFields = (x: TeamLinkView): TeamLinkView => ({
  experienceId: x.experienceId,
  version: x.version,
  association:
    x.association === null
      ? null
      : {
          ...candidateFields(x.association),
          linkedAt: x.association.linkedAt,
          sourceType: 'SITE_MEMBERSHIP',
        },
})

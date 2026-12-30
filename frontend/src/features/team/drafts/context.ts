import type { Team } from '../api'
import type { PublicCompetition } from '../../competition/moderation/types'

/** Shared preflight only; the server repeats these checks inside its transaction. */
export interface DraftContext {
  draft: { teamId: string; teamVersion: number; reviewStatus: string; lifecycle: string }
  team: Team
  source: PublicCompetition | null
}
export function consistent(context: DraftContext, id: string) {
  return (
    context.team.id === id &&
    context.draft.teamId === id &&
    Number.isSafeInteger(context.team.version) &&
    context.team.version > 0 &&
    context.team.version === context.draft.teamVersion &&
    context.team.lifecycle === context.draft.lifecycle &&
    context.team.reviewStatus === context.draft.reviewStatus
  )
}
export function editable(context: DraftContext, id: string, now = Date.now()) {
  const { team, source } = context
  return (
    consistent(context, id) &&
    team.lifecycle === 'ACTIVE' &&
    team.reviewStatus === 'DRAFT' &&
    !!source &&
    source.id === team.scopeId &&
    source.revisionId === team.competitionRevisionId &&
    source.content.entryMode === 'TEAM' &&
    source.content.registrationSuspension !== 'SUSPENDED' &&
    !['ENDED', 'CANCELLED'].includes(source.content.eventProgress ?? '') &&
    Number.isSafeInteger(team.memberCount) &&
    team.memberCount > 0 &&
    Number.isSafeInteger(team.capacity) &&
    team.capacity >= team.memberCount &&
    source.content.minMembers !== null &&
    source.content.maxMembers !== null &&
    Number.isSafeInteger(source.content.minMembers) &&
    Number.isSafeInteger(source.content.maxMembers) &&
    team.capacity >= source.content.minMembers &&
    team.capacity <= source.content.maxMembers &&
    Date.parse(team.recruitmentDeadline) > now &&
    Date.parse(team.recruitmentDeadline) <= Date.parse(source.content.registrationClosesAt ?? '')
  )
}

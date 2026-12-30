import type { Team } from '../api'
import type { PublicCompetition } from '../../competition/moderation/types'

export interface MigrationSource {
  revisionId: string
  entryMode: string
  minMembers: number | null
  maxMembers: number | null
  registrationClosesAt: string | null
  registrationSuspension: string
  eventProgress: string
}
export interface MigrationPreview {
  teamId: string
  teamVersion: number
  boundRevisionId: string
  latestPublicSource: MigrationSource | null
  memberCount: number
  automaticChecksPassed: boolean
  blockers: string[]
  draftAdjustments: string[]
}
export interface MigrationContext {
  team: Team
  preview: MigrationPreview
  source: PublicCompetition | null
  sourceError: string
}
export interface MigrationRequest {
  expectedVersion: number
  expectedBoundRevisionId: number
  targetCompetitionRevisionId: number
  reason: string
  confirmed: true
  eligibilityAcknowledged: true
}
export interface MigrationReceipt {
  migrationId: string
  teamId: string
  version: number
  previousRevisionId: string
  competitionRevisionId: string
  reviewRequired: boolean
}

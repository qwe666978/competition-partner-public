// Synthetic UI fixtures only; no real accounts, competition or source verification.
import { draft, source } from '../recruitment/testFixtures'
import type { MigrationContext, MigrationReceipt } from './types'
export const context: MigrationContext = {
  team: {
    ...draft.team,
    creationCompetitionRevisionId: '31',
    reviewStatus: 'APPROVED',
    version: 4,
  },
  preview: {
    teamId: '11',
    teamVersion: 4,
    boundRevisionId: '31',
    memberCount: 1,
    latestPublicSource: {
      revisionId: '32',
      entryMode: 'TEAM',
      minMembers: 2,
      maxMembers: 5,
      registrationClosesAt: '2099-02-01T00:00:00Z',
      registrationSuspension: 'UNREPORTED',
      eventProgress: 'UNREPORTED',
    },
    automaticChecksPassed: true,
    blockers: [],
    draftAdjustments: [],
  },
  source: {
    ...source,
    revisionId: '32',
    revisionNo: 2,
    content: {
      ...source.content,
      registrationSuspension: 'UNREPORTED',
      eventProgress: 'UNREPORTED',
    },
  },
  sourceError: '',
}
export const receipt: MigrationReceipt = {
  migrationId: '51',
  teamId: '11',
  version: 5,
  previousRevisionId: '31',
  competitionRevisionId: '32',
  reviewRequired: true,
}
export function migrated(): MigrationContext {
  const c = structuredClone(context)
  c.team.competitionRevisionId = c.preview.boundRevisionId = '32'
  c.team.version = c.preview.teamVersion = 5
  c.team.reviewStatus = 'DRAFT'
  c.preview.automaticChecksPassed = false
  c.preview.blockers = ['SOURCE_UNCHANGED']
  return c
}

// Synthetic test data only; no real people, competition or member commitments.
import { draft, source } from '../recruitment/testFixtures'
import type { ScheduleContext } from './api'
export const context: ScheduleContext = {
  draft: {
    teamId: '11',
    teamVersion: 1,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    schedule: { timeZone: null, availability: [] },
  },
  team: draft.team,
  source,
  sourceError: '',
}
export const slot = {
  weekday: 1,
  startMinute: 1140,
  endMinute: 1260,
  validFrom: null,
  validTo: null,
}

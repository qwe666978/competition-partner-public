// Synthetic test data only; no real people, competition or member commitments.
import { draft, source } from '../recruitment/testFixtures'
import type { PositionLocationContext } from './api'
export const context: PositionLocationContext = {
  draft: {
    teamId: '11',
    teamVersion: 1,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    positions: [
      {
        positionId: '41',
        positionCode: 'DEV',
        title: '合成开发岗位',
        locationRequirement: { mode: 'UNKNOWN', cities: [] },
        unavailableCityIds: [],
      },
    ],
  },
  team: draft.team,
  source,
  sourceError: '',
}

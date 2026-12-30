import { context as existing } from '../position-experience/testFixtures'
import type { SportContext } from './api'
export const sport = { id: '8', code: 'SYNTH_SPORT', name: '合成运动（非真实）', enabled: true }
export const context: SportContext = {
  draft: {
    teamId: '11',
    teamVersion: 1,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    sportRequirement: { mode: 'UNKNOWN', sport: null },
  },
  team: existing.team,
  source: existing.source
    ? { ...existing.source, content: { ...existing.source.content, categoryCode: 'SPORTS' } }
    : null,
  sourceError: '',
}

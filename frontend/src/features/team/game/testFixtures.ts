import { context as existing } from '../position-experience/testFixtures'
import type { GameContext } from './api'
export const game = { id: '8', code: 'SYNTH_GAME', name: '合成游戏（非真实）', enabled: true }
export const context: GameContext = {
  draft: {
    teamId: '11',
    teamVersion: 1,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    gameRequirement: { mode: 'UNKNOWN', game: null },
  },
  team: existing.team,
  source: existing.source
    ? { ...existing.source, content: { ...existing.source.content, categoryCode: 'ESPORTS' } }
    : null,
  sourceError: '',
}

import { context as existing } from '../position-experience/testFixtures'
import type { PlatformContext } from './api'
export const game = {
  id: '8',
  code: 'SYNTH_GAME',
  name: '合成游戏（非真实）',
  enabled: true,
  gameId: '9',
}
export const context: PlatformContext = {
  draft: {
    teamId: '11',
    teamVersion: 1,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    gamePlatformRequirement: { mode: 'UNKNOWN', platform: null },
  },
  parent: {
    teamId: '11',
    teamVersion: 1,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    gameRequirement: {
      mode: 'SELECTED',
      game: { id: '9', code: 'PARENT', name: '合成父游戏', enabled: true },
    },
  },
  team: existing.team,
  source: existing.source
    ? { ...existing.source, content: { ...existing.source.content, categoryCode: 'ESPORTS' } }
    : null,
  sourceError: '',
}

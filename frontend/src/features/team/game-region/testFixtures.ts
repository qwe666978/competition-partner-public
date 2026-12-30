import { context as existing } from '../position-experience/testFixtures'
import type { RegionContext } from './api'
export const game = {
  id: '8',
  code: 'SYNTH_REGION',
  name: '合成区服（非真实）',
  enabled: true,
  platformId: '9',
}
export const platform = {
  id: '9',
  gameId: '10',
  code: 'SYNTH_PLATFORM',
  name: '合成平台（非真实）',
  enabled: true,
}
export const context: RegionContext = {
  draft: {
    teamId: '11',
    teamVersion: 1,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    gameRegionRequirement: { mode: 'UNKNOWN', region: null },
  },
  parent: {
    teamId: '11',
    teamVersion: 1,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    gamePlatformRequirement: { mode: 'SELECTED', platform },
  },
  gameParent: {
    teamId: '11',
    teamVersion: 1,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    gameRequirement: {
      mode: 'SELECTED',
      game: { id: '10', code: 'PARENT', name: '合成游戏', enabled: true },
    },
  },
  team: existing.team,
  source: existing.source
    ? { ...existing.source, content: { ...existing.source.content, categoryCode: 'ESPORTS' } }
    : null,
  sourceError: '',
}

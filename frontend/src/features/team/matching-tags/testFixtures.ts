// Isolated UI test data, not real people, competitions or assessments.
import { draft, source, options } from '../recruitment/testFixtures'
import { goalLabels, preferenceLabels } from './tags'
import type { MatchingContext } from './api'
export const catalog = {
  ...options,
  goals: Object.entries(goalLabels).map(([code, label]) => ({ code, label })),
  cooperationPreferences: Object.entries(preferenceLabels).map(([code, label]) => ({
    code,
    label,
  })),
}
export const context: MatchingContext = {
  draft: {
    teamId: '11',
    teamVersion: 1,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    matching: { goals: [], cooperationPreferences: [] },
  },
  team: draft.team,
  source,
  sourceError: '',
  goals: catalog.goals,
  preferences: catalog.cooperationPreferences,
}

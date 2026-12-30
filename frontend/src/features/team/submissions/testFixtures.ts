// Isolated test fixtures only; no real team, skill assessment or official proof.
import type { SubmissionSnapshot } from './api'
export const pending = {
  id: '71',
  submittedVersion: 2,
  state: 'PENDING',
  createdAt: '2026-11-11T00:00:00Z',
  closedAt: null,
}
export const snapshot: SubmissionSnapshot = {
  gameRequirement: { mode: 'UNKNOWN', game: null },
  sportVenueRequirement: { mode: 'UNKNOWN', city: null, venues: [] },
  sportRequirement: { mode: 'UNKNOWN', sport: null },
  schedule: { timeZone: null, availability: [] },
  matching: { goals: [], cooperationPreferences: [] },
  ...pending,
  teamId: '11',
  scopeId: '21',
  competitionRevisionId: '31',
  name: '历史团队',
  goal: '<img src=x onerror=alert(1)>历史目标',
  capacity: 3,
  recruitmentDeadline: '2099-01-01T00:00:00Z',
  cooperationMode: 'OFFLINE',
  cityText: '演示城市',
  captainPositionCode: 'DEV',
  closeReason: null,
  positions: [
    {
      id: '81',
      cooperationRequirement: 'UNKNOWN',
      experienceRequirement: { mode: 'UNKNOWN', expectedCount: null },
      locationRequirement: { mode: 'UNKNOWN', cities: [] },
      sportPositionRequirement: {
        mode: 'UNKNOWN',
        hardRequired: false,
        sport: null,
        positions: [],
      },
      sportLevelRequirement: { mode: 'UNKNOWN', hardRequired: false, sport: null, selection: null },
      timeRequirement: { syncMode: 'UNKNOWN', weeklyHours: null, hardMinimum: false },
      code: 'DEV',
      title: '历史岗位',
      targetCount: 3,
      requirementsText: '历史要求',
      skills: [
        {
          skillId: '4',
          name: '历史技能名',
          domain: 'ARTS',
          requiredLevel: 3,
          importance: 2,
          hardRequired: true,
        },
      ],
    },
  ],
}

// Unit-test illustrations only; not real recruitment, people or official qualifications.
import type { PublicRecruitmentDetail, PublicRecruitmentItem } from './types'
export const item: PublicRecruitmentItem = {
  id: '11',
  scopeId: '21',
  competitionRevisionId: '31',
  recruitmentVersion: 3,
  name: '演示招募（非真实）',
  goal: '共同完成一项演示作品，不是真实招募。',
  capacity: 3,
  memberCount: 1,
  recruitmentDeadline: '2099-01-01T00:00:00Z',
  cooperationMode: 'ONLINE',
  cityText: null,
  approvedAt: '2026-11-12T00:00:00Z',
}
export const detail: PublicRecruitmentDetail = {
  team: item,
  captainPositionCode: 'DEV',
  positions: [
    {
      code: 'DEV',
      title: '开发协作',
      targetCount: 1,
      requirementsText: '明确岗位职责（演示）。',
      skills: [
        {
          skillId: '1',
          name: 'Java',
          domain: 'TECHNOLOGY',
          requiredLevel: 3,
          importance: 2,
          hardRequired: true,
        },
      ],
    },
    { code: 'DESIGN', title: '设计协作', targetCount: 2, requirementsText: null, skills: [] },
  ],
}

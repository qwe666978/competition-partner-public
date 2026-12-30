import { http } from '../../../api/http'
import type { Team } from '../api'
import type { SubmissionSnapshot } from '../submissions/api'

// 复用审核快照中字段的类型，不合成审核编号、时间或结论。
export type DraftPreview = Pick<
  SubmissionSnapshot,
  | 'positions'
  | 'matching'
  | 'schedule'
  | 'sportRequirement'
  | 'sportVenueRequirement'
  | 'gameRequirement'
  | 'gamePlatformRequirement'
  | 'gameRegionRequirement'
> & {
  team: Team
  cooperationMode: string | null
  cityText: string | null
  captainPositionCode: string | null
  omittedPositionCodes: string[]
}
export async function previewDraft(id: string): Promise<DraftPreview> {
  const preview: DraftPreview = (
    await http.get(`/me/teams/${encodeURIComponent(id)}/recruitment-draft/preview`)
  ).data.data
  if (
    preview?.team?.id !== id ||
    !Number.isSafeInteger(preview.team.version) ||
    preview.team.version < 1 ||
    !Array.isArray(preview.positions) ||
    !Array.isArray(preview.omittedPositionCodes) ||
    !Array.isArray(preview.matching?.goals) ||
    !Array.isArray(preview.matching?.cooperationPreferences) ||
    !Array.isArray(preview.schedule?.availability)
  )
    throw new Error('未能核对同一版本的招募内容，请重新读取。')
  return preview
}

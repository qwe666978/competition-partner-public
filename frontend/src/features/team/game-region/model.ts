import { isRegionSnapshot as frozen, type RegionRule } from './editorModel'
import { isPlatformSnapshot } from '../game-platform/model'
export type { RegionRule } from './editorModel'
export function isRegionSnapshot(
  value: unknown,
  platform: unknown,
  game: unknown,
): value is RegionRule {
  if (!frozen(value)) return false
  if (value.mode === 'UNKNOWN') return true
  return (
    isPlatformSnapshot(platform, game) &&
    platform.mode === 'SELECTED' &&
    value.region?.platformId === platform.platform?.id
  )
}

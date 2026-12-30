import { ApiError, http } from '../../../api/http'
import {
  validVersion,
  validId,
  validIntent,
  ordered,
  type Preference,
  type Intent,
  type Catalog,
  type Game,
} from './model'
const invalid = () =>
  new ApiError(502, {
    code: 'GAME_SETTINGS_CONTRACT_INVALID',
    message: '游戏意愿响应无法核对，请重新读取服务器状态。',
  })
const keys = (v: object, expected: string) => Object.keys(v).sort().join(',') === expected
function game(v: unknown): v is Game {
  if (!v || typeof v !== 'object') return false
  const s = v as Game
  return (
    validId(s.id) &&
    typeof s.code === 'string' &&
    /^[A-Z][A-Z0-9_]{1,39}$/.test(s.code) &&
    typeof s.name === 'string' &&
    !!s.name.trim() &&
    s.name.length <= 60 &&
    !/[\p{Cc}\p{Cf}]/u.test(s.name)
  )
}
function preference(v: unknown): Preference {
  if (!v || typeof v !== 'object') throw invalid()
  const p = v as Preference
  if (
    !keys(p, 'games,mode,version') ||
    !validVersion(p.version) ||
    !Array.isArray(p.games) ||
    !p.games.every(
      (s) => game(s) && keys(s, 'code,enabled,id,name') && typeof s.enabled === 'boolean',
    ) ||
    !validIntent({ mode: p.mode, gameIds: p.games.map((s) => s.id) }) ||
    (p.version === 0 && p.mode !== 'UNKNOWN')
  )
    throw invalid()
  return structuredClone(p)
}
function editable(v: number) {
  if (!validVersion(v) || v >= Number.MAX_SAFE_INTEGER)
    throw new Error('请重新读取可安全编辑的版本。')
}
export const gamePreferenceApi = {
  async readIntent() {
    return preference((await http.get('/me/game-preference')).data.data)
  },
  async saveIntent(version: number, choice: Intent) {
    editable(version)
    if (!validIntent(choice)) throw new Error('请选择1～5个电竞游戏，或明确未填写/暂无意愿。')
    const body = { expectedVersion: version, mode: choice.mode, gameIds: ordered(choice.gameIds) }
    const p = preference((await http.put('/me/game-preference', body)).data.data)
    if (
      p.version !== version + 1 ||
      p.mode !== body.mode ||
      ordered(p.games.map((s) => s.id)).join(',') !== body.gameIds.join(',')
    )
      throw invalid()
    return p
  },
  async catalog(page: number, keyword: string): Promise<Catalog> {
    if (!Number.isSafeInteger(page) || page < 1 || keyword.length > 60)
      throw new Error('请核对分页与搜索条件。')
    const p: Catalog = (await http.get('/matching-games', { params: { page, size: 20, keyword } }))
      .data.data
    if (
      !p ||
      !keys(p, 'items,page,size,total') ||
      p.page !== page ||
      p.size !== 20 ||
      !validVersion(p.total) ||
      !Array.isArray(p.items) ||
      p.items.length > 20 ||
      p.items.length > p.total ||
      !p.items.every((s) => game(s) && keys(s, 'code,id,name')) ||
      new Set(p.items.map((s) => s.id)).size !== p.items.length
    )
      throw invalid()
    return structuredClone(p)
  },
}

import { http } from '../../../api/http'
import { esportsEnabled } from '../../release/features'
import { sources } from '../esports/api'
import { type Area } from './links'

const stateLabels = {
  FILLED: '已填写',
  EMPTY: '未填写',
  SOME_SAVED: '有填写',
  PARTIAL: '部分填写',
  NONE: '暂无意愿',
  NO_VENUE: '暂无可达场地',
  CHECK: '需核对',
  SEE_SAVED: '查看已保存项',
  UNDECLARED: '未声明',
  PARTIAL_DECLARATION: '部分声明',
  DECLARED: '已声明',
  SELECT_REGION: '先选区服',
  CHECK_REGION: '需核对区服',
}
type State = keyof typeof stateLabels
export interface Check {
  title: string
  state: string
  code: State | 'UNAVAILABLE'
  edit: string
  use: boolean | null
  authorize: string
  prerequisite?: string
}

const profile = '/account/matching-profile'
const basicGrant = '/account/matching-consent'
const gameForm = '/account/game-profile'
const gameGrant = gameForm + '?tab=access'

function field(key: string, title: string, edit: string, authorize = edit, prerequisite = '') {
  return { key, title, edit, authorize, prerequisite }
}
function game(key: keyof typeof sources, title: string, edit = gameForm) {
  return field(key, title, edit, gameGrant, sources[key][1])
}

// 只允许前端定义的入口、字段和文案。响应中的额外内容不进入页面或助手上下文。
const fields = {
  general: [
    field('SKILLS', '技能标签', profile, basicGrant),
    field('COMMON_TIME', '共同时间', profile, basicGrant),
    field('GOALS', '合作目标', profile, basicGrant),
    field('PREFERENCES', '合作偏好', profile, basicGrant),
    field('MODE', '线上与线下', '/account/personal-cooperation'),
    field('CITY', '合作城市', '/account/personal-location'),
    field('EXPERIENCE', '同领域经历', '/account/experience-matching-settings'),
  ],
  sports: [
    field('SPORT', '运动项目', '/account/personal-sport'),
    field('POSITION', '运动位置', '/account/sport-positions', '/account/sport-position-matching'),
    field('LEVEL', '自评水平', '/account/sport-levels', '/account/sport-level-matching'),
    field('VENUE', '可达场地', '/account/sport-venues', '/account/sport-venue-matching'),
    field('TIME', '训练时间', profile, '/account/sport-time-matching'),
    field('GOALS', '合作目标', profile, basicGrant),
  ],
  esports: [
    game('GAME', '游戏意愿', '/account/personal-game'),
    game('PLATFORM', '游戏平台', '/account/game-platforms'),
    game('REGION', '游戏区服', '/account/game-regions'),
    game('ROLE', '游戏位置'),
    game('RANK', '赛季段位'),
    game('TIME', '训练时间', profile),
    game('GOAL', '合作目标', profile),
    game('COMMUNICATION', '沟通偏好', profile),
  ],
}
interface Entry {
  field: string
  state: State
  useForMatching: boolean
  requiresBaseConsent: boolean
}
interface Summary {
  area: Area
  checks: Entry[]
}

export async function readChecks(area: Area): Promise<Check[]> {
  if (area === 'esports' && !esportsEnabled.value) throw new Error('当前未启用电竞')
  const summary: Summary = (await http.get('/me/matching-setup', { params: { area } })).data.data
  if (summary?.area !== area || !Array.isArray(summary.checks))
    throw new Error('匹配状态读取失败，请重新检查。')
  return fields[area].map(({ key, title, edit, authorize, prerequisite }): Check => {
    const matches = summary.checks.filter((item) => item?.field === key)
    const item = matches[0]
    if (
      matches.length !== 1 ||
      !item ||
      typeof item.state !== 'string' ||
      !Object.hasOwn(stateLabels, item.state) ||
      typeof item.useForMatching !== 'boolean' ||
      typeof item.requiresBaseConsent !== 'boolean' ||
      (item.requiresBaseConsent && (item.useForMatching || !prerequisite))
    ) {
      return { title, edit, authorize, state: '读取失败', code: 'UNAVAILABLE', use: null }
    }
    return {
      title,
      edit,
      authorize,
      state: stateLabels[item.state],
      code: item.state,
      use: item.useForMatching,
      prerequisite: item.requiresBaseConsent ? prerequisite : undefined,
    }
  })
}

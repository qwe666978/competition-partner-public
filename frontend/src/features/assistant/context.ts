import { esportsEnabled } from '../release/features'
import type { InjectionKey } from 'vue'
import { setupLink } from '../matching/setup/links'
import type { Item, EmptyReason } from '../matching/recommendations/api'

export interface AssistantPreview {
  title: string
  explanation: string
  draft: string
  actions?: AssistantAction[]
}
// The panel resolves these keys locally. No path is accepted from the model or the API.
const actions = {
  competitions: { label: '查看其他赛事', to: '/competitions' },
  teams: { label: '浏览公开招募', to: '/teams' },
  general: { label: '检查匹配资料', to: setupLink('') },
  sports: { label: '检查体育资料', to: setupLink('SPORTS') },
  esports: { label: '检查电竞资料', to: '/account/matching-setup?area=esports' },
}
type AssistantAction = keyof typeof actions
export function localActions(preview?: AssistantPreview) {
  return (preview?.actions ?? [])
    .filter((key) => Object.hasOwn(actions, key) && (key !== 'esports' || esportsEnabled.value))
    .map((key) => actions[key])
}
const setup = (category: string): AssistantAction =>
  category === 'SPORTS' ? 'sports' : category === 'ESPORTS' ? 'esports' : 'general'

export const offerExplanation: InjectionKey<(preview: AssistantPreview) => void> =
  Symbol('offerExplanation')

// Never interpolate labels from a server response. Names, IDs, URLs, free text and other
// people's recommendations are deliberately absent from both the preview and the draft.
const categories: Record<string, string> = {
  ACADEMIC: '学术知识',
  TECHNOLOGY: '科技创新',
  ENTREPRENEURSHIP: '创新创业',
  ARTS: '艺术设计',
  SPORTS: '体育竞技',
  ESPORTS: '电竞',
  OTHER: '其他竞赛',
}
const registration: Record<string, string> = {
  NOT_OPEN: '尚未开始报名',
  OPEN: '报名时间窗口内',
  CLOSED: '报名时间已截止',
  SUSPENDED: '报名暂停',
  UNKNOWN: '报名时间待核实',
}
const factors: Record<string, string> = {
  S: '技能互补',
  T: '共同时间',
  G: '合作目标',
  E: '自填经验',
  L: '合作方式与城市',
  P: '合作偏好',
  Rpos: '位置意愿',
  V: '自述水平',
  Venu: '可达场地',
  Rank: '赛季段位',
  C: '沟通偏好',
}
const known = (map: Record<string, string>, key: string) =>
  typeof key === 'string' && (key !== 'ESPORTS' || esportsEnabled.value) && Object.hasOwn(map, key)
    ? map[key]
    : undefined
export function competitionPreview(
  category: string,
  entryMode: string,
  status: string,
  progress?: string,
): AssistantPreview | null {
  const domain = known(categories, category)
  if (!domain || !['INDIVIDUAL', 'TEAM'].includes(entryMode)) return null
  const mode = entryMode === 'TEAM' ? '团队赛' : '个人赛'
  const timing = known(registration, status) ?? '报名时间待核实'
  if (progress === 'ENDED' || progress === 'CANCELLED') {
    const state = progress === 'ENDED' ? '已结束' : '已取消'
    return {
      title: '如何看这场赛事的记录',
      explanation: '这场赛事' + state + '。可以回看已公布的资料，下一届安排请以主办方新公告为准。',
      draft: '我看到一场' + state + '的' + domain + mode + '。如何查找新一届的通知？',
      actions: ['competitions'],
    }
  }
  const action =
    status === 'CLOSED' || status === 'SUSPENDED'
      ? '请先查官方公告有无更新，站内记录不能延长报名时间。'
      : '请复制详情里的官网地址，核对报名时间与参赛资格。'
  return {
    title: '如何参加这场赛事',
    actions:
      entryMode === 'TEAM' && status !== 'CLOSED' && status !== 'SUSPENDED'
        ? ['teams', 'competitions']
        : ['competitions'],
    explanation:
      action +
      (entryMode === 'TEAM' ? '组队完成后仍需按官方要求报名。' : '参加个人赛无需在站内建队。'),
    draft: `赛事信息为${domain}、${mode}、${timing}。请解释这个状态，列出在站内和官网分别要核对的事项。`,
  }
}
export function positionPreview(item: Item): AssistantPreview | null {
  const domain = known(categories, item.categoryCode)
  if (
    item.userId !== null ||
    !domain ||
    !['RANKED', 'INSUFFICIENT_PROFILE', 'NEEDS_CONFIRMATION'].includes(item.status)
  )
    return null
  const ranked = item.status === 'RANKED'
  if (
    ranked &&
    (item.score === null || !Number.isFinite(item.score) || item.score < 0 || item.score > 100)
  )
    return null
  const info = ranked
    ? `合作适配度 ${item.score} / 100`
    : item.status === 'INSUFFICIENT_PROFILE'
      ? '资料不足，未显示分数'
      : '合作条件待确认，未显示分数'
  const summary: string[] = []
  const missing: string[] = []
  for (const part of item.status === 'NEEDS_CONFIRMATION' ? [] : item.parts.slice(0, 9)) {
    const label = known(factors, part.feature)
    if (!label) continue
    if (!part.known) missing.push(label)
    else if (
      ranked &&
      part.contribution !== null &&
      Number.isFinite(part.contribution) &&
      part.contribution >= 0 &&
      part.contribution <= 100
    )
      summary.push(`${label}贡献 ${part.contribution} 分`)
  }
  if (missing.length) summary.push('待补充或授权的项目有' + missing.join('、'))
  const reason =
    item.status === 'NEEDS_CONFIRMATION'
      ? '请先对照岗位核对尚未确定的合作条件。'
      : missing.length
        ? '可先检查' + missing.join('、') + '的填写和授权。'
        : '该分数只反映可核对的合作条件。'
  return {
    title: '如何看这条岗位推荐',
    actions: [setup(item.categoryCode), 'teams'],
    explanation: reason + '请另行确认官方参赛资格，适配度不表示成功概率。',
    draft: [
      `我的${domain}岗位推荐显示${info}`,
      ...summary,
      '请解释推荐结果和我下一步可以核对的事项。',
    ].join('。'),
  }
}

export function emptyPreview(
  reason: EmptyReason | null | undefined,
  category: string,
): AssistantPreview | null {
  if (reason !== 'NO_PUBLIC_POSITIONS' && reason !== 'NO_AVAILABLE_MATCH') return null
  if (category && !known(categories, category)) return null
  const noPositions = reason === 'NO_PUBLIC_POSITIONS'
  return {
    title: '为什么没有岗位推荐',
    explanation: noPositions
      ? '选择的范围里暂时没有可供推荐的公开岗位。可以换个领域、清除赛事筛选，或稍后再看。无需为此修改授权。'
      : '有公开岗位，但这次没有可推荐的结果。席位、成员关系和合作条件都可能影响结果。可以检查自己的填写与授权，也可以直接浏览公开招募。',
    draft: noPositions
      ? '所选范围暂无公开岗位。我可以怎么找队伍或创建自己的招募？'
      : '公开招募中没有适合我的推荐。请列出我可以自行检查的筛选条件和资料设置。',
    actions: noPositions ? ['teams', 'competitions'] : [setup(category), 'teams'],
  }
}

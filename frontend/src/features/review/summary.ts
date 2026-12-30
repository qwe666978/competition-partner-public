export const dimensions = {
  COMPLETION: '工作完成度',
  COMMUNICATION: '沟通能力',
  PUNCTUALITY: '时间观念',
  COLLABORATION: '团队协作',
  RESPONSIBILITY: '责任心',
}
type Dimension = keyof typeof dimensions
export type ReviewSummary =
  | { state: 'INSUFFICIENT' }
  | {
      state: 'AVAILABLE'
      reviewers: number
      teams: number
      samples: number
      means: { dimension: Dimension; average: number }[]
    }
const count = (v: unknown, min: number): v is number =>
  typeof v === 'number' && Number.isSafeInteger(v) && v >= min
const object = (v: unknown): v is Record<string, unknown> =>
  !!v && typeof v === 'object' && !Array.isArray(v)
/** 公开端只接收汇总所需的五个维度；样本缺失或响应异常时不显示分数。 */
export function parseSummary(value: unknown): ReviewSummary | undefined {
  if (!object(value)) return
  if (value.state === 'INSUFFICIENT') return { state: 'INSUFFICIENT' }
  if (
    value.state !== 'AVAILABLE' ||
    !count(value.reviewers, 3) ||
    !count(value.teams, 2) ||
    !count(value.samples, Math.max(value.reviewers, value.teams)) ||
    !Array.isArray(value.means) ||
    value.means.length !== 5
  )
    return
  const means: { dimension: Dimension; average: number }[] = []
  for (const d of Object.keys(dimensions) as Dimension[]) {
    const item = value.means.find((v) => object(v) && v.dimension === d)
    if (
      !object(item) ||
      typeof item.average !== 'number' ||
      !Number.isFinite(item.average) ||
      item.average < 1 ||
      item.average > 5
    )
      return
    means.push({ dimension: d, average: item.average })
  }
  return {
    state: 'AVAILABLE',
    reviewers: value.reviewers,
    teams: value.teams,
    samples: value.samples,
    means,
  }
}

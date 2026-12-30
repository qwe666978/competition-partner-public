import { expect, it } from 'vitest'
import { dimensions, parseSummary } from './summary'
const ready = {
  state: 'AVAILABLE',
  reviewers: 3,
  teams: 2,
  samples: 4,
  means: Object.keys(dimensions).map((dimension) => ({ dimension, average: 3.2 })),
}
it('公开摘要要求独立队友、团队和完整合法五维', () => {
  expect(parseSummary(ready)).toEqual(ready)
  for (const partial of [
    { reviewers: 2 },
    { teams: 1 },
    { samples: 2 },
    { means: ready.means.slice(1) },
    { means: Array(5).fill(ready.means[0]) },
    { means: ready.means.map((m) => ({ ...m, average: 0 })) },
  ])
    expect(parseSummary({ ...ready, ...partial })).toBeUndefined()
})
it('只渲染授权后的数字，不带出正文和不足样本', () => {
  expect(parseSummary({ ...ready, reason: '假设有额外字段' })).toEqual(ready)
  expect(parseSummary({ ...ready, state: 'INSUFFICIENT' })).toEqual({ state: 'INSUFFICIENT' })
})

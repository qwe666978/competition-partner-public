import { beforeEach, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import Snapshot from './PositionSportLevelSnapshot.vue'
import { isRule, isScale, isSnapshot, updateBody, empty } from './model'
import { positionLevelApi } from './api'
import { http } from '../../../api/http'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
const sport = { id: '8', code: 'SYNTH_SPORT', name: '合成项目', enabled: true }
const levels = Array.from({ length: 20 }, (_, index) => ({
  index,
  code: 'L_' + index,
  name: '合成等级' + index,
}))
const scale = { id: '9', code: 'SYNTH_SCALE', name: '合成量表', levels }
const unknown = { mode: 'UNKNOWN', hardRequired: false, sport: null, selection: null }
const range = {
  mode: 'RANGE',
  hardRequired: true,
  sport,
  selection: {
    scaleId: '9',
    scaleCode: scale.code,
    scaleName: scale.name,
    scaleEnabled: true,
    minimum: levels[0],
    maximum: levels[19],
    target: levels[10],
  },
}
beforeEach(() => vi.resetAllMocks())
it('缺失和矛盾规则不当作未填写', () => {
  expect(isRule(unknown)).toBe(true)
  for (const v of [
    null,
    undefined,
    {},
    { ...unknown, hardRequired: true },
    { ...unknown, selection: range.selection },
    { ...unknown, extra: 1 },
  ])
    expect(isRule(v)).toBe(false)
})
it('20项完整量表与草稿停用状态区分冻结状态', () => {
  expect(isScale(scale)).toBe(true)
  expect(isRule(range)).toBe(true)
  expect(isSnapshot(range)).toBe(true)
  const inactive = { ...range, selection: { ...range.selection, scaleEnabled: false } }
  expect(isRule(inactive)).toBe(true)
  expect(isSnapshot(inactive)).toBe(false)
})
it.each(
  [
    [],
    levels.slice(0, 1),
    [...levels, levels[0]],
    levels.map((l, i) => ({ ...l, index: i === 19 ? 18 : i })),
    levels.map((l) => ({ ...l, code: 'DUP' })),
  ].map((items) => ({ items })),
)('拒绝不完整或不连续量表 %#', ({ items }) =>
  expect(isScale({ ...scale, levels: items })).toBe(false),
)
it('第0和19级、同级闭区间及可空目标', () => {
  expect(
    updateBody(1, 'RANGE', false, {
      scaleId: '9',
      minimumIndex: 0,
      maximumIndex: 19,
      targetIndex: 0,
    }).minimumIndex,
  ).toBe(0)
  expect(
    updateBody(1, 'RANGE', true, {
      scaleId: '9',
      minimumIndex: 19,
      maximumIndex: 19,
      targetIndex: null,
    }).maximumIndex,
  ).toBe(19)
})
it.each([
  { minimumIndex: -1, maximumIndex: 19, targetIndex: null },
  { minimumIndex: 0, maximumIndex: 20, targetIndex: null },
  { minimumIndex: 10, maximumIndex: 9, targetIndex: null },
  { minimumIndex: 3, maximumIndex: 4, targetIndex: 2 },
  { minimumIndex: null, maximumIndex: 19, targetIndex: null },
])('拒绝非法区间 %#', (c) =>
  expect(() => updateBody(1, 'RANGE', false, { scaleId: '9', ...c })).toThrow(),
)
it('ANY和UNKNOWN不能夹带区间、必需或不安全版本', () => {
  for (const m of ['ANY', 'UNKNOWN'] as const) {
    expect(() => updateBody(1, m, true, empty())).toThrow()
    expect(() => updateBody(1, m, false, { ...empty(), scaleId: '9' })).toThrow()
  }
  expect(() => updateBody(Number.MAX_SAFE_INTEGER, 'ANY', false, empty())).toThrow()
})
it('请求只保留七个业务字段、不带操作者或响应元数据', async () => {
  vi.mocked(http.put).mockResolvedValue({
    data: { data: { id: '11', version: 2, lifecycle: 'ACTIVE' } },
  })
  await positionLevelApi.save(
    '11',
    'DEV',
    { ...updateBody(1, 'ANY', false, empty()), actorId: '99' } as never,
    'synthetic_key_123456',
  )
  expect(vi.mocked(http.put).mock.calls[0][1]).toEqual({
    expectedVersion: 1,
    mode: 'ANY',
    hardRequired: false,
    ...empty(),
  })
})
const draft = {
  teamId: '11',
  teamVersion: 1,
  reviewStatus: 'DRAFT',
  lifecycle: 'ACTIVE',
  positionId: '7',
  positionCode: 'DEV',
  title: '合成岗位',
  draftEnabled: true,
  sportLevelRequirement: unknown,
}
it.each([
  { ...draft, teamId: '12' },
  { ...draft, positionCode: 'ALT' },
  { ...draft, sportLevelRequirement: null },
  { ...draft, teamVersion: 0 },
  { ...draft, privateData: 'no' },
])('草稿错对象或契约不完整拒绝 %#', async (value) => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: value } })
  await expect(positionLevelApi.read('11', 'DEV')).rejects.toThrow()
})
it('可选量表严格核对对象与整版定义，空结果仅接受null', async () => {
  const a = {
    teamId: '11',
    teamVersion: 1,
    positionId: '7',
    positionCode: 'DEV',
    sportId: '8',
    scale,
  }
  vi.mocked(http.get).mockResolvedValue({ data: { data: a } })
  expect(await positionLevelApi.available('11', 'DEV')).toEqual(a)
  for (const value of [
    { ...a, teamId: '12' },
    { ...a, scale: undefined },
    { ...a, scale: { ...scale, levels: [] } },
    { ...a, sportId: '01' },
  ]) {
    vi.mocked(http.get).mockResolvedValue({ data: { data: value } })
    await expect(positionLevelApi.available('11', 'DEV')).rejects.toThrow()
  }
})
it('冻结快照文字安全渲染且明确边界', () => {
  const w = mount(Snapshot, {
    props: {
      requirement: { ...range, selection: { ...range.selection, scaleName: '<em>原样</em>' } },
    },
  })
  expect(w.find('em').exists()).toBe(false)
  expect(w.text()).toContain('<em>原样</em>')
  expect(w.text()).toContain('不改变申请或入队')
  w.unmount()
})
it('损坏快照显示错误而非默认未填写', () => {
  const w = mount(Snapshot, { props: { requirement: undefined } })
  expect(w.text()).toContain('不能当作未填写')
  w.unmount()
})

import { describe, expect, it, vi, beforeEach } from 'vitest'
import { mount } from '@vue/test-utils'
import Snapshot from './PositionSportSnapshot.vue'
import { isPositionSportRule, isPositionSportSnapshot, updateBody } from './model'
import { positionSportApi } from './api'
import { http } from '../../../api/http'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
const item = { id: '8', code: 'SYNTH_ROLE', name: '合成测试位置', enabled: true }
const unknown = { mode: 'UNKNOWN', hardRequired: false, sport: null, positions: [] }
const selected = { mode: 'SELECTED', hardRequired: true, sport: item, positions: [item] }
beforeEach(() => vi.resetAllMocks())
describe('岗位运动位置边界', () => {
  it('缺失和不完整响应不能当作未填写', () => {
    expect(isPositionSportRule(unknown)).toBe(true)
    for (const v of [
      undefined,
      {},
      { ...unknown, hardRequired: true },
      { ...unknown, positions: [item] },
      { ...unknown, extra: true },
    ])
      expect(isPositionSportRule(v)).toBe(false)
  })
  it('草稿可保留停用项，冻结快照不可把停用当作提交时启用', () => {
    const value = { ...selected, positions: [{ ...item, enabled: false }] }
    expect(isPositionSportRule(value)).toBe(true)
    expect(isPositionSportSnapshot(value)).toBe(false)
    expect(isPositionSportSnapshot(selected)).toBe(true)
  })
  it('归一化操作请求但不改调用者数组', () => {
    const ids = ['10', '2']
    expect(updateBody(3, 'SELECTED', false, ids).sportPositionIds).toEqual(['2', '10'])
    expect(ids).toEqual(['10', '2'])
  })
  it.each(
    [[], ['1', '1'], ['01'], ['9223372036854775808'], ['1', '2', '3', '4', '5', '6']].map(
      (ids) => ({ ids }),
    ),
  )('拒绝非法选择$ids', ({ ids }) => {
    expect(() => updateBody(3, 'SELECTED', false, ids)).toThrow()
  })
  it('不限位置不能携带必需或位置，不接受不安全版本', () => {
    expect(() => updateBody(3, 'ANY', true, [])).toThrow()
    expect(() => updateBody(3, 'UNKNOWN', false, ['8'])).toThrow()
    expect(() => updateBody(Number.MAX_SAFE_INTEGER, 'ANY', false, [])).toThrow()
  })
})
describe('私有接口契约', () => {
  const draft = {
    teamId: '11',
    teamVersion: 3,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    positionId: '9',
    positionCode: 'DEV',
    title: '合成岗位',
    draftEnabled: true,
    sportPositionRequirement: unknown,
  }
  it('精确团队与岗位路径，拒绝错对象或缺失规则', async () => {
    vi.mocked(http.get).mockResolvedValueOnce({ data: { data: draft } })
    expect(await positionSportApi.read('11', 'DEV')).toEqual(draft)
    expect(http.get).toHaveBeenCalledWith('/me/teams/11/positions/DEV/sport-draft')
    for (const v of [
      { ...draft, positionCode: 'OTHER' },
      { ...draft, teamId: '12' },
      { ...draft, sportPositionRequirement: null },
    ]) {
      vi.mocked(http.get).mockResolvedValueOnce({ data: { data: v } })
      await expect(positionSportApi.read('11', 'DEV')).rejects.toThrow()
    }
  })
  it('保存仅发送已确认业务字段和原操作键', async () => {
    vi.mocked(http.put).mockResolvedValueOnce({
      data: { data: { id: '11', version: 4, lifecycle: 'ACTIVE' } },
    })
    const key = 'synthetic_key_123456'
    await positionSportApi.save('11', 'DEV', updateBody(3, 'SELECTED', false, ['10', '2']), key)
    expect(http.put).toHaveBeenCalledWith(
      '/me/teams/11/positions/DEV/sport-draft',
      { expectedVersion: 3, mode: 'SELECTED', hardRequired: false, sportPositionIds: ['2', '10'] },
      { headers: { 'Idempotency-Key': key } },
    )
  })
  it('异常成功回执阻止误报保存成功', async () => {
    vi.mocked(http.put).mockResolvedValueOnce({
      data: { data: { id: '11', version: 99, lifecycle: 'ACTIVE' } },
    })
    await expect(
      positionSportApi.save('11', 'DEV', updateBody(3, 'ANY', false, []), 'synthetic_key_123456'),
    ).rejects.toThrow()
  })
})
describe('审核快照展示', () => {
  it('缺失规则明确提示异常', () => {
    const w = mount(Snapshot, { props: { requirement: undefined } })
    expect(w.get('[role=alert]').text()).toContain('不能当作未填写')
    w.unmount()
  })
  it('冻结名称与必需含义可见，不将声明当作能力', () => {
    const w = mount(Snapshot, { props: { requirement: selected } })
    expect(w.text()).toContain('合成测试位置')
    expect(w.text()).toContain('满足任一位置即可')
    expect(w.text()).toContain('声明为匹配必需')
    expect(w.text()).toContain('不证明能力或资格')
    w.unmount()
  })
})

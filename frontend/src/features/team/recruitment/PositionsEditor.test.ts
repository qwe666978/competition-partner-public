import { expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import { draft } from './testFixtures'
import { fromDraft } from './form'
import PositionsEditor from './PositionsEditor.vue'

function setup(memberCount: number = 2, targetCount = 3) {
  const d = structuredClone(draft)
  d.positions[0]!.memberCount = memberCount
  d.positions[0]!.targetCount = targetCount
  const model = fromDraft(d).positions
  const w = mount(PositionsEditor, {
    props: {
      modelValue: model,
      captain: 'DEV',
      protectedCode: null,
      baselinePositions: d.positions,
      skills: [],
    },
  })
  return { w, model }
}
it('shows occupancy with snapshot context and links the numeric lower bound to its description', () => {
  const { w } = setup()
  expect(w.get('.position-occupancy').text()).toBe('读取时已占 2 人')
  expect(w.text()).toContain('不代表官方报名人数')
  expect(w.get('#DEV-target').attributes('min')).toBe('2')
  expect(w.get('#DEV-target').attributes('aria-describedby')).toBe(
    'DEV-occupancy position-occupancy-policy',
  )
  w.unmount()
})
it('prevents removing occupied positions even when a click is triggered directly', async () => {
  const { w, model } = setup()
  const remove = w.findAll('button').find((button) => button.text() === '从工作稿停用')!
  expect(remove.attributes()).toHaveProperty('disabled')
  await remove.trigger('click')
  expect(model).toHaveLength(1)
  w.unmount()
})
it('shows zero as a real count and permits removing an unprotected empty position', async () => {
  const { w, model } = setup(0)
  expect(w.get('.position-occupancy').text()).toBe('读取时已占 0 人')
  const remove = w.findAll('button').find((button) => button.text() === '从工作稿停用')!
  expect(remove.attributes('disabled')).toBeUndefined()
  await remove.trigger('click')
  expect(model).toHaveLength(0)
  w.unmount()
})
it('reports an existing target deficit without lowering the actual count', () => {
  const { w } = setup(3, 2)
  expect(w.text()).toContain('读取时已占 3 人')
  expect(w.text()).toContain('目标人数不足，请至少设置 3 人')
  expect(w.get('#DEV-target').element).toHaveProperty('value', '2')
  expect(w.get('#DEV-target').attributes('min')).toBe('3')
  w.unmount()
})
it('labels an unsaved new position separately from a server-read zero count', async () => {
  const { w } = setup(0)
  await w.setProps({ baselinePositions: [] })
  expect(w.get('.position-occupancy').text()).toBe('新增岗位，尚未分配成员。')
  expect(w.text()).not.toContain('读取时已占 0 人')
  w.unmount()
})

it('keeps edited empty roles restorable locally and preserves their skills and code', async () => {
  const { w, model } = setup(0)
  const omitted: typeof model = []
  await w.setProps({ omitted })
  model[0]!.title = '修改后名称'
  const original = structuredClone(model[0]!)
  await w
    .findAll('button')
    .find((b) => b.text() === '从工作稿停用')!
    .trigger('click')
  expect(omitted).toEqual([original])
  expect(w.text()).toContain('正式退役')
  await w.get('button[aria-label="恢复岗位 修改后名称"]').trigger('click')
  expect(model).toEqual([original])
  expect(omitted).toHaveLength(0)
  w.unmount()
})
it('discards an unsaved new role without presenting it as a persisted omission', async () => {
  const { w, model } = setup(0)
  const omitted: typeof model = []
  await w.setProps({ baselinePositions: [], omitted })
  await w
    .findAll('button')
    .find((b) => b.text() === '移除新增岗位')!
    .trigger('click')
  expect(model).toHaveLength(0)
  expect(omitted).toHaveLength(0)
  w.unmount()
})
it('shows newly acquired occupants in omitted roles and restores without moving members', async () => {
  const { w, model } = setup(2)
  const omitted = [structuredClone(model[0]!)]
  model.splice(0)
  await w.setProps({ omitted })
  expect(w.text()).toContain('读取时已占 2 人')
  expect(w.text()).toContain('请先恢复原岗')
  await w.get('button[aria-label="恢复岗位 开发"]').trigger('click')
  expect(model[0]?.code).toBe('DEV')
  expect(w.get('#DEV-target').attributes('min')).toBe('2')
  w.unmount()
})
it('shows missing omitted counts instead of inventing zero', async () => {
  const { w, model } = setup(0)
  const omitted = [structuredClone(model[0]!)]
  model.splice(0)
  await w.setProps({ omitted, baselinePositions: [{ ...draft.positions[0]!, memberCount: -1 }] })
  expect(w.text()).toContain('读取时已占 未知 人')
  expect(w.text()).toContain('占用信息异常')
  w.unmount()
})
it('does not restore a twenty-first active role', async () => {
  const { w, model } = setup(0)
  const omitted = [{ ...structuredClone(model[0]!), code: 'OLD' }]
  for (let i = 1; i < 20; i++) model.push({ ...structuredClone(model[0]!), code: 'P' + i })
  await w.setProps({ omitted })
  const restore = w.get('button[aria-label="恢复岗位 开发"]')
  expect(restore.attributes()).toHaveProperty('disabled')
  await restore.trigger('click')
  expect(model).toHaveLength(20)
  expect(omitted).toHaveLength(1)
  w.unmount()
})

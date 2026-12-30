import { expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import Snapshot from './MatchingTagsSnapshot.vue'
it('renders frozen labels and explicitly describes unknown empty lists', () => {
  const w = mount(Snapshot, {
    props: { matching: { goals: ['AWARD'], cooperationPreferences: [] } },
  })
  expect(w.text()).toContain('争取奖项')
  expect(w.text()).toContain('未填写 / 未知')
  expect(w.text()).toContain('送审时冻结')
  w.unmount()
})
it.each([
  undefined,
  null,
  {},
  { goals: ['<img onerror=alert(1)>'], cooperationPreferences: [] },
  { goals: ['AWARD', 'AWARD'], cooperationPreferences: [] },
])('invalid snapshot %j is not silently empty', (matching) => {
  const w = mount(Snapshot, { props: { matching } })
  expect(w.text()).toContain('不能按未填写处理')
  expect(w.text()).not.toContain('未填写 / 未知')
  expect(w.find('img').exists()).toBe(false)
  w.unmount()
})

import { expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import View from './TeamSportSnapshot.vue'
import { sport } from './testFixtures'
it('missing snapshot is not invented as an unknown declaration', () => {
  const w = mount(View, { props: { requirement: undefined } })
  expect(w.get('[role="alert"]').text()).toContain('不能按未填写处理')
})
it('explicit unknown remains distinct', () => {
  const w = mount(View, { props: { requirement: { mode: 'UNKNOWN', sport: null } } })
  expect(w.text()).toContain('未填写；不从赛事标题')
  expect(w.find('[role="alert"]').exists()).toBe(false)
})
it('frozen name and enabled flag never claim current availability or full suitability', () => {
  const w = mount(View, { props: { requirement: { mode: 'SELECTED', sport } } })
  expect(w.text()).toContain(sport.name)
  expect(w.text()).toContain('提交时启用不代表当前仍启用')
  expect(w.text()).toContain('不代表成员意愿')
})

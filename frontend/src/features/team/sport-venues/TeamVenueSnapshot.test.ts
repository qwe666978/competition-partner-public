import { expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import View from './TeamVenueSnapshot.vue'
import { selected, venues } from './testFixtures'
it.each([
  undefined,
  { ...selected, venues: [] },
  { ...selected, venues: [{ ...venues[0], enabled: false }] },
])('does not turn malformed snapshot into unknown %#', (value) => {
  const w = mount(View, { props: { requirement: value } })
  expect(w.get('[role="alert"]').text()).toContain('不能按未填写处理')
  w.unmount()
})
it('renders explicit unknown without inferring personal reachability', () => {
  const w = mount(View, { props: { requirement: { mode: 'UNKNOWN', city: null, venues: [] } } })
  expect(w.text()).toContain('不从旧城市文字或个人可达资料推断')
  expect(w.find('[role="alert"]').exists()).toBe(false)
  w.unmount()
})
it('escapes frozen labels and distinguishes historical status from current permission', () => {
  const w = mount(View, {
    props: { requirement: { ...selected, venues: [{ ...venues[0], name: '<em>合成场地</em>' }] } },
  })
  expect(w.text()).toContain('<em>合成场地</em>')
  expect(w.find('em').exists()).toBe(false)
  expect(w.text()).toContain('接受下列任一场地')
  expect(w.text()).toContain('提交时启用不代表当前仍启用')
  w.unmount()
})

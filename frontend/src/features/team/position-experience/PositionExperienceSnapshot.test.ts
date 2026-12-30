import { it, expect } from 'vitest'
import { mount } from '@vue/test-utils'
import Component from './PositionExperienceSnapshot.vue'
import { hasPositionExperience, isExperienceRule } from './model'
it.each([
  { mode: 'UNKNOWN', expectedCount: null },
  { mode: 'UNLIMITED', expectedCount: null },
  { mode: 'EXPECTED', expectedCount: 1 },
  { mode: 'EXPECTED', expectedCount: 20 },
])('renders explicit frozen rule %j', (requirement) => {
  const w = mount(Component, { props: { requirement } })
  expect(isExperienceRule(requirement)).toBe(true)
  expect(w.text()).toContain('不是申请或入队门槛')
  expect(w.find('[role=alert]').exists()).toBe(false)
  w.unmount()
})
it.each([
  undefined,
  null,
  {},
  { mode: 'UNKNOWN', expectedCount: 0 },
  { mode: 'UNLIMITED', expectedCount: 1 },
  { mode: 'EXPECTED', expectedCount: null },
  { mode: 'EXPECTED', expectedCount: 0 },
  { mode: 'EXPECTED', expectedCount: 21 },
  { mode: 'EXPECTED', expectedCount: '2' },
  { mode: 'EXPECTED', expectedCount: 2, privateEvidence: 'secret' },
])('invalid snapshot is not interpreted as unknown %j', (requirement) => {
  expect(hasPositionExperience([{ experienceRequirement: requirement }])).toBe(false)
  const w = mount(Component, { props: { requirement } })
  expect(w.get('[role=alert]').text()).toContain('不能按未填写或不限处理')
  expect(w.text()).not.toContain('secret')
  w.unmount()
})

import { expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import Snapshot from './PositionCooperationSnapshot.vue'
import { cooperationLabels } from './model'
it.each([undefined, null, 1, 'HYBRID', { mode: 'EITHER' }])(
  'bad snapshot alerts rather than defaulting %j',
  (requirement) => {
    const w = mount(Snapshot, { props: { requirement } })
    expect(w.get('[role=alert]').text()).toContain('不能按未填写处理')
    w.unmount()
  },
)
it.each(Object.entries(cooperationLabels))('renders frozen %s', (requirement, label) => {
  const w = mount(Snapshot, { props: { requirement } })
  expect(w.text()).toContain('合作方式要求：' + label)
  expect(w.find('[role=alert]').exists()).toBe(false)
  w.unmount()
})

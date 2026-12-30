import { expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import Snapshot from './PositionTimeSnapshot.vue'
it.each([undefined, null, { syncMode: 'REQUIRED', weeklyHours: 0, hardMinimum: true }])(
  'bad snapshot alerts, never defaults %j',
  (requirement) => {
    const w = mount(Snapshot, { props: { requirement } })
    expect(w.get('[role=alert]').text()).toContain('不能按未填写处理')
    w.unmount()
  },
)
it('renders explicit unknown and no-sync separately', () => {
  for (const syncMode of ['UNKNOWN', 'NOT_REQUIRED']) {
    const w = mount(Snapshot, {
      props: { requirement: { syncMode, weeklyHours: null, hardMinimum: false } },
    })
    expect(w.text()).toContain('未填写 / 未知')
    expect(w.text().includes('不代表双方接受异步')).toBe(syncMode === 'NOT_REQUIRED')
    w.unmount()
  }
})
it('shows actual frozen hours and matching-only limit', () => {
  const w = mount(Snapshot, {
    props: { requirement: { syncMode: 'REQUIRED', weeklyHours: 2.5, hardMinimum: true } },
  })
  expect(w.text()).toContain('2.5')
  expect(w.text()).toContain('仅用于后续匹配筛选')
  w.unmount()
})

import { expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import Snapshot from './ScheduleSnapshot.vue'
import { slot } from './testFixtures'
it('renders frozen local time, midnight, dates and privacy meaning', () => {
  const w = mount(Snapshot, {
    props: {
      schedule: {
        timeZone: 'America/New_York',
        availability: [{ ...slot, endMinute: 1440, validFrom: '2026-11-16', validTo: null }],
      },
    },
  })
  expect(w.text()).toContain('周一 19:00～24:00')
  expect(w.text()).toContain('2026-11-16 至 结束不限')
  expect(w.text()).toContain('America/New_York')
  expect(w.text()).toContain('不代表成员承诺')
  w.unmount()
})
it.each([null, 'Asia/Shanghai'])(
  'empty schedule with timezone %j is explicitly unknown',
  (timeZone) => {
    const w = mount(Snapshot, { props: { schedule: { timeZone, availability: [] } } })
    expect(w.text()).toContain('未填写 / 未知，不代表全天可用')
    w.unmount()
  },
)
it.each([
  undefined,
  null,
  {},
  { timeZone: '<img src=x onerror=alert(1)>', availability: [] },
  { timeZone: null, availability: [slot] },
])('invalid schedule %j does not silently mean empty', (schedule) => {
  const w = mount(Snapshot, { props: { schedule } })
  expect(w.text()).toContain('不能按未填写处理')
  expect(w.text()).not.toContain('未填写 / 未知')
  expect(w.find('img').exists()).toBe(false)
  w.unmount()
})

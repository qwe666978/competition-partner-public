import { expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import Snapshot from './TeamGameSnapshot.vue'
import { game } from './testFixtures'

it('distinguishes a frozen unknown from a missing or malformed snapshot', () => {
  for (const requirement of [
    undefined,
    null,
    { mode: 'SELECTED', game: { ...game, enabled: false } },
  ]) {
    const w = mount(Snapshot, { props: { requirement } })
    expect(w.get('[role=alert]').text()).toContain('不能按未填写处理')
    w.unmount()
  }
  const w = mount(Snapshot, { props: { requirement: { mode: 'UNKNOWN', game: null } } })
  expect(w.text()).toContain('未填写；不从赛事标题或成员资料推断')
  expect(w.find('[role=alert]').exists()).toBe(false)
  w.unmount()
})
it('renders the frozen name as text and states the current-availability boundary', () => {
  const w = mount(Snapshot, {
    props: {
      requirement: {
        mode: 'SELECTED',
        game: { ...game, name: '<img src=x onerror=alert(1)>合成' },
      },
    },
  })
  expect(w.text()).toContain('<img src=x onerror=alert(1)>合成')
  expect(w.find('img').exists()).toBe(false)
  expect(w.text()).toContain('提交时启用不代表当前仍启用')
  expect(w.text()).toContain('不代表成员意愿、官方资格')
  w.unmount()
})

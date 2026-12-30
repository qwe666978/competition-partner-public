import { expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import Component from './TeamPlatformSnapshot.vue'
import { isPlatformSnapshot } from './model'
const game = { mode: 'SELECTED', game: { id: '1', code: 'GAME', name: '合成游戏', enabled: true } }
const platform = { id: '2', gameId: '1', code: 'PLATFORM', name: '合成平台', enabled: true }
it.each([
  undefined,
  null,
  {},
  { mode: 'UNKNOWN' },
  { mode: 'UNKNOWN', platform },
  { mode: 'SELECTED', platform: { ...platform, gameId: '3' } },
  { mode: 'SELECTED', platform: { ...platform, enabled: false } },
  { mode: 'SELECTED', platform: { ...platform, id: '01' } },
  { mode: 'SELECTED', platform: { ...platform, privateEvidence: 'secret' } },
])('invalid or foreign snapshot is never treated as unknown %#', (requirement) => {
  const w = mount(Component, { props: { requirement, game } })
  expect(w.get('[role=alert]').text()).toContain('不能按未填写')
  expect(w.text()).not.toContain('secret')
  w.unmount()
})
it('explicit unknown is distinguished from absent response', () => {
  const w = mount(Component, { props: { requirement: { mode: 'UNKNOWN', platform: null }, game } })
  expect(w.find('[role=alert]').exists()).toBe(false)
  expect(w.text()).toContain('未填写；不从游戏名称')
  w.unmount()
})
it('renders frozen name as text with historical boundaries', () => {
  const w = mount(Component, {
    props: {
      requirement: { mode: 'SELECTED', platform: { ...platform, name: '<img src=x>合成' } },
      game,
    },
  })
  expect(w.find('img').exists()).toBe(false)
  expect(w.text()).toContain('<img src=x>合成')
  expect(w.text()).toContain('提交时启用不代表当前仍启用')
  expect(w.text()).toContain('不证明成员设备')
  w.unmount()
})
it.each([
  null,
  { mode: 'UNKNOWN', game: null },
  { ...game, game: { ...game.game, enabled: false } },
])('selected platform needs coherent frozen game %#', (g) => {
  expect(isPlatformSnapshot({ mode: 'SELECTED', platform }, g)).toBe(false)
})

import { expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import Component from './TeamRegionSnapshot.vue'
import SharedSnapshot from '../submissions/RecruitmentSnapshot.vue'
import { snapshot } from '../submissions/testFixtures'
import { isRegionSnapshot } from './model'
const game = { mode: 'SELECTED', game: { id: '1', code: 'GAME', name: '合成游戏', enabled: true } }
const platform = {
  mode: 'SELECTED',
  platform: { id: '2', gameId: '1', code: 'PLATFORM', name: '合成平台', enabled: true },
}
const region = { id: '3', platformId: '2', code: 'REGION', name: '合成区服', enabled: true }
it.each([
  undefined,
  null,
  {},
  { mode: 'UNKNOWN' },
  { mode: 'UNKNOWN', region },
  { mode: 'SELECTED', region: { ...region, platformId: '4' } },
  { mode: 'SELECTED', region: { ...region, enabled: false } },
  { mode: 'SELECTED', region: { ...region, id: '01' } },
  { mode: 'SELECTED', region: { ...region, privateEvidence: 'secret' } },
])('missing or invalid snapshots fail closed %#', (requirement) => {
  const w = mount(Component, { props: { requirement, platform, game } })
  expect(w.get('[role=alert]').text()).toContain('不能按未填写')
  expect(w.text()).not.toContain('secret')
  w.unmount()
})
it('explicit unknown differs from absent response', () => {
  const w = mount(Component, {
    props: { requirement: { mode: 'UNKNOWN', region: null }, platform, game },
  })
  expect(w.find('[role=alert]').exists()).toBe(false)
  expect(w.text()).toContain('未填写；不从游戏或平台名称')
  w.unmount()
})
it('frozen name is escaped and is not current eligibility', () => {
  const w = mount(Component, {
    props: {
      requirement: { mode: 'SELECTED', region: { ...region, name: '<img src=x>合成' } },
      platform,
      game,
    },
  })
  expect(w.find('img').exists()).toBe(false)
  expect(w.text()).toContain('<img src=x>合成')
  expect(w.text()).toContain('提交时启用不代表当前仍启用')
  expect(w.text()).toContain('不证明成员账号资格')
  w.unmount()
})
it.each([
  undefined,
  null,
  { mode: 'UNKNOWN', platform: null },
  { ...platform, platform: { ...platform.platform, gameId: '4' } },
  { ...platform, platform: { ...platform.platform, enabled: false } },
])('requires the exact frozen platform and game %#', (p) => {
  expect(isRegionSnapshot({ mode: 'SELECTED', region }, p, game)).toBe(false)
})
it('rejects a disabled frozen game', () => {
  expect(
    isRegionSnapshot({ mode: 'SELECTED', region }, platform, {
      ...game,
      game: { ...game.game, enabled: false },
    }),
  ).toBe(false)
})

it('private submission composition passes the complete frozen parent chain', () => {
  const record = {
    ...snapshot,
    gameRequirement: { mode: 'SELECTED' as const, game: game.game },
    gamePlatformRequirement: { mode: 'SELECTED' as const, platform: platform.platform },
    gameRegionRequirement: { mode: 'SELECTED' as const, region },
  }
  const w = mount(SharedSnapshot, { props: { snapshot: record } })
  const section = w.get('section[aria-label="送审游戏区服要求"]')
  expect(section.text()).toContain('合成区服')
  expect(section.find('[role=alert]').exists()).toBe(false)
  w.unmount()
})
it('older submission absence remains an explicit unreadable section', () => {
  const w = mount(SharedSnapshot, { props: { snapshot } })
  const section = w.get('section[aria-label="送审游戏区服要求"]')
  expect(section.get('[role=alert]').text()).toContain('不能按未填写')
  w.unmount()
})

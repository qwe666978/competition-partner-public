import { mount, flushPromises } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { defineComponent, h, nextTick, ref } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import NavigationGroup from '../../components/NavigationGroup.vue'
import { provideNavigationState } from '../../components/navigationState'
import { useSessionStore } from '../../stores/session'
import { esportsEnabled } from '../release/features'
import SettingsNavigation from './AccountSettingsNavigation.vue'

const sections = [
  '',
  'security',
  'security/recovery',
  'discovery-settings',
  'invitation-settings',
  'matching-setup',
  'matching-profile',
  'matching-consent',
  'personal-cooperation',
  'personal-location',
  'experience-matching-settings',
  'personal-sport',
  'sport-positions',
  'sport-position-matching',
  'sport-levels',
  'sport-level-matching',
  'sport-venues',
  'sport-venue-matching',
  'sport-time-matching',
  'recommendation-sharing',
  'personal-game',
  'game-matching',
  'game-platforms',
  'game-platform-matching',
  'game-regions',
  'game-region-matching',
  'game-profile',
  'game-profile?tab=access',
].map((key) => (key ? '/account/' + key : '/account'))

async function setup(games = true, missing: string[] = []) {
  esportsEnabled.value = games
  const pinia = createPinia()
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      ...sections
        .filter((path) => !path.includes('?') && !missing.includes(path))
        .map((path) => ({ path, component: { template: '<div />' } })),
      { path: '/:pathMatch(.*)*', name: 'not-found', component: { template: '<div />' } },
    ],
  })
  await router.push('/account/matching-profile')
  const visible = ref(true)
  const w = mount(
    defineComponent({
      setup() {
        provideNavigationState()
        return () =>
          h('div', [
            h(NavigationGroup, { title: '顶栏', name: 'main', top: true }),
            visible.value &&
              h(NavigationGroup, { title: '资料与安全', name: 'account', initialOpen: true }),
            visible.value && h(NavigationGroup, { title: '我的团队', name: 'account' }),
            h(SettingsNavigation),
          ])
      },
    }),
    { global: { plugins: [pinia, router] } },
  )
  return { w, router, session: useSessionStore(pinia), visible }
}

afterEach(() => {
  esportsEnabled.value = false
})

describe('资料与隐私设置', () => {
  it('一次只展示一个分类，切分类不跳转，选中城市后仍从属于合作方式', async () => {
    const { w, router } = await setup()
    const panel = w.get('.account-shortcuts details').element as HTMLDetailsElement
    panel.open = true
    const tabs = w.findAll('.settings-sections button')
    expect(tabs.map((t) => t.text())).toEqual(['个人设置', '合作资料', '体育', '电竞'])
    const rows = w.findAll('.settings-row')
    const visible = () => {
      const shown = rows.map((row) => (row.element as HTMLElement).style.display !== 'none')
      expect(tabs.map((tab) => tab.attributes('aria-pressed') === 'true')).toEqual(shown)
      return shown
    }
    expect(visible()).toEqual([false, true, false, false])
    await tabs[2]!.trigger('click')
    expect(visible()).toEqual([false, false, true, false])
    expect(router.currentRoute.value.path).toBe('/account/matching-profile')
    await tabs[1]!.trigger('click')
    await w.get('.settings-index [href="/account/personal-location"]').trigger('click')
    await flushPromises()
    expect(visible()).toEqual([false, true, false, false])
    expect(w.get('.settings-row .parent-active').text()).toBe('个人合作方式')
    await tabs[0]!.trigger('click')
    for (const key of ['discovery-settings', 'security']) {
      await w.get('.settings-index [href="/account/' + key + '"]').trigger('click')
      await flushPromises()
      expect(panel.open).toBe(true)
      expect(visible()).toEqual([true, false, false, false])
    }
    w.unmount()
  })
  it('只改变当前标记，28 个入口的数量、顺序和所属分组保持不变', async () => {
    const { w, router } = await setup()
    const panel = w.get('.account-shortcuts details').element as HTMLDetailsElement
    panel.open = true
    const map = () =>
      w.findAll('.settings-row').map((row) => row.findAll('a').map((a) => a.attributes('href')))
    const initial = map()
    expect(initial.flat()).toEqual(sections)
    for (const path of [...sections, '/account/matching-setup?area=sports']) {
      await router.push(path)
      expect(map()).toEqual(initial)
      expect(w.get('.account-shortcuts details').element).toBe(panel)
      expect(panel.open).toBe(true)
      const current = w.findAll('.settings-index a[aria-current="page"]')
      expect(current.map((a) => a.attributes('href'))).toEqual([path.split('?area=')[0]])
    }
    w.unmount()
  })

  it('保留最后的手动选择，只在当前会话内记住，离开设置页不增加菜单', async () => {
    const { w, router, session } = await setup()
    const panel = () => w.get('.account-shortcuts details').element as HTMLDetailsElement
    expect(panel().open).toBe(false)
    panel().open = true
    await router.push('/teams')
    expect(w.find('.account-shortcuts').exists()).toBe(false)
    await router.push('/account/security')
    expect(panel().open).toBe(true)
    panel().open = false
    await router.push('/account/personal-location')
    expect(panel().open).toBe(false)
    panel().open = true
    session.authGeneration++
    await router.push('/notifications')
    await router.push('/account')
    expect(panel().open).toBe(false)
    w.unmount()
  })

  it('不把电竞入口加入未开启电竞的站点', async () => {
    const { w, router } = await setup(false)
    expect(w.findAll('.settings-index a').map((a) => a.attributes('href'))).toEqual(
      sections.slice(0, 20),
    )
    await router.push('/account/game-profile')
    expect(w.find('.account-shortcuts').exists()).toBe(false)
    w.unmount()
  })

  it('基本资料和账号安全平级，城市归入合作方式，子页面保留父级且能直接返回', async () => {
    const { w, router } = await setup()
    const roots = () => w.findAll('.settings-roots > li > a').map((a) => a.attributes('href'))
    const initial = roots()
    expect(initial.slice(0, 2)).toEqual(['/account', '/account/security'])
    expect(initial).not.toContain('/account/personal-location')
    expect(initial).not.toContain('/account/security/recovery')
    for (const [parent, child] of [
      ['personal-cooperation', 'personal-location'],
      ['security', 'security/recovery'],
      ['sport-positions', 'sport-position-matching'],
      ['sport-levels', 'sport-level-matching'],
      ['sport-venues', 'sport-venue-matching'],
      ['personal-game', 'game-matching'],
      ['game-platforms', 'game-platform-matching'],
      ['game-regions', 'game-region-matching'],
      ['game-profile', 'game-profile?tab=access'],
    ] as const) {
      await router.push('/account/' + child)
      const owner = w.get('.settings-index .parent-active')
      expect(owner.attributes('href')).toBe('/account/' + parent)
      expect(
        owner.element.parentElement?.querySelector('.settings-children a')?.getAttribute('href'),
      ).toBe('/account/' + child)
      expect(w.get('.settings-trail a:last-of-type').attributes('href')).toBe('/account/' + parent)
      expect(roots()).toEqual(initial)
      await w.get('.page-back').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/account/' + parent)
    }
    w.unmount()
  })

  it('只列出已注册的 18 个入口，缺少恢复子页仍可切到账号安全', async () => {
    const absent = [
      '/account/security/recovery',
      '/account/matching-setup',
      '/account/game-profile',
    ]
    const { w, router } = await setup(false, absent)
    const expected = sections.slice(0, 20).filter((path) => !absent.includes(path))
    expect(expected).toHaveLength(18)
    const panel = w.get('.account-shortcuts details').element as HTMLDetailsElement
    panel.open = true
    for (const path of expected) {
      await router.push(path)
      expect(w.findAll('.settings-index a').map((a) => a.attributes('href'))).toEqual(expected)
      expect(panel.open).toBe(true)
      expect(w.get('.settings-index [aria-current]').attributes('href')).toBe(path)
    }
    w.unmount()
  })

  it('两个页内分组可同时展开，返回时分别保留手动展开和收起', async () => {
    const { w, visible } = await setup()
    const sidebar = () =>
      w
        .findAll(':scope > details:not(.navigation-group--top)')
        .map((el) => el.element as HTMLDetailsElement)
    expect(sidebar().map((el) => el.open)).toEqual([true, false])
    expect(sidebar().every((el) => !el.hasAttribute('name'))).toBe(true)
    sidebar()[1]!.open = true
    expect(sidebar().map((el) => el.open)).toEqual([true, true])
    sidebar()[0]!.open = false
    visible.value = false
    await nextTick()
    visible.value = true
    await nextTick()
    expect(sidebar().map((el) => el.open)).toEqual([false, true])
    w.unmount()
  })

  it('未保存表单拦截跳转时不折叠，正常跳转只关闭顶部悬浮菜单', async () => {
    const { w, router } = await setup()
    const top = w.get('.navigation-group--top').element as HTMLDetailsElement
    expect(top.getAttribute('name')).toBe('main')
    top.open = true
    const inline = w.get('.account-shortcuts details').element as HTMLDetailsElement
    inline.open = true
    const off = router.beforeEach(() => false)
    await w.get('.page-back').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/account/matching-profile')
    await w.get('.settings-index [href="/account/security"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/account/matching-profile')
    expect(w.get('.settings-index [aria-current]').attributes('href')).toBe(
      '/account/matching-profile',
    )
    expect([top.open, inline.open]).toEqual([true, true])
    off()
    await router.push('/account/security')
    expect([top.open, inline.open]).toEqual([false, true])
    w.unmount()
  })
})

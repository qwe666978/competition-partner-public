import { createPinia } from 'pinia'
import { mount, flushPromises } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { describe, expect, it } from 'vitest'
import { useSessionStore } from '../../stores/session'
import type { UserProfile } from '../auth/types'
import ProfileDestinations from './ProfileDestinations.vue'
import AccountSettingsNavigation from './AccountSettingsNavigation.vue'
import TeamRequirementLinks from '../team/TeamRequirementLinks.vue'
import { esportsEnabled } from '../release/features'
import { accountSections } from './accountSections'

const routes = [
  '/account',
  '/account/security',
  '/account/competition-favorites',
  '/account/competition-drafts',
  '/account/competition-leads',
  '/account/teams',
  '/account/team-memberships',
  '/account/team-applications',
  '/account/team-invitations',
  '/account/captain-transfers',
  '/account/recommendations',
  '/account/matching-candidates',
  '/account/matching-setup',
  '/account/experiences',
  '/account/reviews',
  '/account/resume-publication',
  '/notifications',
  '/account/reminders',
  '/account/reports',
  '/admin/overview',
]
function routerFor(paths: string[]) {
  return createRouter({
    history: createMemoryHistory(),
    routes: paths.map((path) => ({ path, component: { template: '<div/>' } })),
  })
}
describe('个人中心分层导航', () => {
  it.each(['USER', 'MODERATOR', 'ADMIN'])('侧栏只保留模块，按 %s 控制后台入口', async (role) => {
    const pinia = createPinia()
    const session = useSessionStore(pinia)
    session.user = { id: '1', roles: [role] } as UserProfile
    const router = routerFor(routes)
    await router.push('/account')
    const w = mount(ProfileDestinations, { global: { plugins: [pinia, router] } })
    expect(w.find('details').exists()).toBe(false)
    expect(w.findAll('a').map((a) => a.text())).toEqual([
      '基本资料',
      '账号安全',
      '我的赛事',
      '我的团队',
      '岗位推荐',
      '合作资料',
      '履历与评价',
      '消息与反馈',
      ...(role === 'USER' ? [] : ['审核工作台']),
    ])
    expect(w.findAll('a[href*="sport-"]')).toHaveLength(0)
    expect(w.findAll('a[href="/account/matching-setup"]')).toHaveLength(1)
    if (role !== 'USER') {
      session.user.roles = ['USER']
      await flushPromises()
      expect(w.find('a[href^="/admin/"]').exists()).toBe(false)
    }
    w.unmount()
  })
  it('不生成不存在的提醒或举报入口，个人设置与团队邀请分开', () => {
    const paths = new Set(
      routes.filter((p) => !['/account/reminders', '/account/reports'].includes(p)),
    )
    const items = accountSections(paths, true)
    expect(items.find((m) => m.entry === '/notifications')?.title).toBe('站内通知')
    const all = items.flatMap((m) => m.pages.map(([path]) => path))
    expect(all).toEqual([...paths].slice(2))
    expect(new Set(all).size).toBe(all.length)
  })
  it('同一模块只有一套固定页签，提醒设置和举报均由通知进入', async () => {
    const pinia = createPinia()
    const router = routerFor([...routes, '/account/teams/:id'])
    await router.push('/notifications')
    const w = mount(AccountSettingsNavigation, { global: { plugins: [pinia, router] } })
    const targets = () => w.findAll('.module-pages a').map((a) => a.attributes('href'))
    for (const section of accountSections(new Set(routes))) {
      for (const [path] of section.pages) {
        await router.push(path)
        if (section.pages.length === 1) expect(targets()).toEqual([])
        else {
          expect(targets()).toEqual(['/account', ...section.pages.map(([url]) => url)])
          expect(
            w.findAll('.module-pages a[aria-current="page"]').map((a) => a.attributes('href')),
          ).toEqual([path])
        }
      }
    }
    await router.push('/account/teams/37')
    expect(targets()).toEqual([])
    w.unmount()
  })
})

describe('团队的分类入口', () => {
  it.each(['ACADEMIC', 'TECHNOLOGY', 'ARTS', 'ENTREPRENEURSHIP', 'SPORTS', 'ESPORTS', 'OTHER'])(
    '%s 不混入其他领域的要求',
    async (category) => {
      const skills = ['ACADEMIC', 'TECHNOLOGY', 'ARTS', 'ENTREPRENEURSHIP'].includes(category)
      const router = routerFor(['/account/teams/:id/:section'])
      await router.push('/account/teams/19/matching')
      esportsEnabled.value = true
      try {
        const w = mount(TeamRequirementLinks, {
          props: { teamId: '19', category },
          global: { plugins: [router] },
        })
        const paths = w.findAll('a').map((a) => a.attributes('href')?.split('/').at(-1))
        expect(paths).toEqual([
          'matching',
          'schedule',
          'position-time',
          ...(skills ? ['position-cooperation', 'position-experience', 'position-location'] : []),
          ...(category === 'SPORTS'
            ? ['sport', 'sport-venues', 'position-sport', 'position-sport-level']
            : []),
          ...(category === 'ESPORTS' ? ['game', 'game-platform', 'game-region', 'game-jobs'] : []),
        ])
        esportsEnabled.value = false
        await flushPromises()
        expect(w.findAll('a[href*="/game"]')).toHaveLength(0)
        w.unmount()
      } finally {
        esportsEnabled.value = false
      }
    },
  )
})

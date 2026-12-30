import { describe, it, vi, expect } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { parentPage, returnWithinSite } from './pageReturn'

function historyAt(back: string | null, position = 4) {
  const history = createMemoryHistory()
  history.replace('/account/security', { position, back })
  const router = createRouter({
    history,
    routes: [
      ...['/account', '/account/security', '/login', '/register', '/forgot-password', '/teams'].map(
        (path) => ({ path, component: {} }),
      ),
      { path: '/:pathMatch(.*)*', name: 'not-found', component: {} },
    ],
  })
  const previous = vi.spyOn(router, 'back').mockImplementation(() => {})
  const fallback = vi.spyOn(router, 'replace').mockResolvedValue()
  return { router, previous, fallback }
}

describe('站内返回', () => {
  it.each([
    ['/account/team-memberships/49', '/account/team-memberships'],
    ['/account/team-applications/8', '/account/team-applications'],
    ['/account/team-invitations/6', '/account/team-invitations'],
    ['/account/captain-transfers/3', '/account/captain-transfers'],
    ['/account/competition-leads/17', '/account/competition-leads'],
    ['/account/review-followups/76', '/account/reviews'],
    ['/admin/overview', '/account'],
    ['/admin/competition-publication', '/admin/overview'],
    ['/admin/matching-games/7/options', '/admin/matching-games'],
    ['/account/teams/18/applications/21', '/account/teams/18/applications'],
    ['/account/teams/18/submissions/2', '/account/teams/18/submissions'],
    ['/account/teams/18/recommendations/DEV', '/account/teams/18/recommendations'],
    ['/account/teams/18/position-sport/DF', '/account/teams/18/position-sport'],
    ['/account/teams/18/position-sport-level/DF', '/account/teams/18/position-sport-level'],
    ['/account/experiences/46/history/2/team-link', '/account/experiences/46/history'],
    ['/account/experiences/46/awards/1/edit', '/account/experiences/46/awards'],
    ['/account/experiences/46/awards/1/remove', '/account/experiences/46/awards'],
    [
      '/account/experiences/46/revisions/2/evidence-reviews/9',
      '/account/experiences/46/revisions/2/evidence-reviews',
    ],
  ])('直达 %s 可以逐级返回所属列表', (path, parent) => {
    expect(parentPage(path)).toBe(parent)
  })

  it('同一会话中交给路由后退，保留选中的筛选条件和浏览器前进记录', () => {
    const { router, previous, fallback } = historyAt('/teams?sort=DEADLINE_ASC#positions')
    returnWithinSite(router, 2, '/account')
    expect(previous).toHaveBeenCalledOnce()
    expect(fallback).not.toHaveBeenCalled()
  })

  it.each([
    null,
    '/login?next=/account',
    '/register',
    '/forgot-password',
    '/missing',
    'https://example.test',
    '//example.test',
    '/\\example.test',
  ])('没有可靠站内来源时回到所属模块 %s', (back) => {
    const { router, previous, fallback } = historyAt(back)
    returnWithinSite(router, 2, '/account')
    expect(previous).not.toHaveBeenCalled()
    expect(fallback).toHaveBeenCalledWith('/account')
  })

  it('不退回当前身份建立之前的页面', () => {
    const { router, previous, fallback } = historyAt('/teams')
    returnWithinSite(router, 4, '/account')
    expect(previous).not.toHaveBeenCalled()
    expect(fallback).toHaveBeenCalledWith('/account')
  })

  it('直接打开带 UUID 的经历子页，返回本条经历，不退到列表或接受路径拼接', () => {
    const entry = '/account/experiences/ade1511e-a5c5-4002-bf2d-f59ff7adb419'
    expect(parentPage(entry + '/awards')).toBe(entry)
    expect(parentPage(entry + '/revisions/3/evidence')).toBe(entry)
    expect(parentPage('/account/experiences/..%2Fprivate/edit')).toBe('/account/experiences')
  })

  it('直接打开子页时指向所属页面，不在登录或公开履历页插入私有导航', () => {
    expect(parentPage('/account/personal-location', '/account/personal-cooperation')).toBe(
      '/account/personal-cooperation',
    )
    expect(parentPage('/account/security')).toBe('/account')
    expect(parentPage('/account')).toBe('/')
    expect(parentPage('/teams/42')).toBe('/teams')
    expect(parentPage('/competitions/20')).toBe('/competitions')
    expect(parentPage('/competitions/20/create-team')).toBe('/competitions/20')
    expect(parentPage('/teams/42/apply')).toBe('/teams/42')
    expect(parentPage('/account/teams/42/members')).toBe('/account/teams/42')
    expect(parentPage('/account/teams/42/reviews/43')).toBe('/account/reviews')
    expect(parentPage('/account/experiences/3/edit')).toBe('/account/experiences/3')
    expect(parentPage('/account/experiences/new')).toBe('/account/experiences')
    expect(parentPage('/admin/competition-leads/3')).toBe('/admin/competition-leads')
    expect(parentPage('/login')).toBeUndefined()
    expect(parentPage('/resumes/abc')).toBeUndefined()
  })
})

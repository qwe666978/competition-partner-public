import type { Router } from 'vue-router'

// 新标签页和登录后的第一屏没有可靠的站内上一页，按所属模块降一级。
export function parentPage(path: string, parent?: string) {
  if (parent) return parent
  if (path === '/account') return '/'
  if (path === '/notifications') return '/account'
  // 从收藏夹或通知直达详情时，先回到对应清单，避免用户重新寻找所属模块。
  const list = path.match(
    /^(\/account\/(?:competition-leads|team-applications|team-invitations|team-memberships|captain-transfers))\/[^/]+$/,
  )
  if (list) return list[1]
  if (path.startsWith('/account/review-followups/')) return '/account/reviews'
  if (path === '/admin/overview') return '/account'
  if (path.startsWith('/admin/'))
    return path.match(/^(\/admin\/[a-z-]+)\/.+/)?.[1] ?? '/admin/overview'
  // 留在同一条记录。经历编号是 UUID，团队和赛事编号是数字。
  const record = path.match(
    /^(\/(?:account\/teams|account\/experiences|teams|competitions))\/([^/]+)\/([^/]+)/,
  )
  if (record) {
    const [, base, id, section] = record
    if (
      base === '/account/teams' &&
      section &&
      ['reviews', 'received-reviews', 'cooperation-windows', 'cooperation-partners'].includes(
        section,
      )
    ) {
      // 历史队友可以查评价，但不一定还能访问团队管理页。
      return '/account/reviews'
    }
    if (id && /^(?:\d+|[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12})$/i.test(id)) {
      const detail = base + '/' + id
      const subpath = path.slice(detail.length)
      if (base === '/account/teams') {
        const parent = subpath.match(
          /^\/(applications|submissions|recommendations|position-sport|position-sport-level)\/[^/]+$/,
        )
        if (parent) return detail + '/' + parent[1]
      }
      if (base === '/account/experiences') {
        if (/^\/awards\/[^/]+\/(edit|remove)$/.test(subpath)) return detail + '/awards'
        if (subpath.startsWith('/history/')) return detail + '/history'
        const reviews = subpath.match(/^(\/revisions\/\d+\/evidence-reviews)\/[^/]+$/)
        if (reviews) return detail + reviews[1]
      }
      return detail
    }
  }
  if (path.startsWith('/competitions/')) return '/competitions'
  if (path.startsWith('/teams/')) return '/teams'
  if (!path.startsWith('/account/')) return
  return path.match(/^(\/account\/(?:teams|experiences|competition-drafts))\//)?.[1] ?? '/account'
}

// 不读取 next、referrer 或站外地址。使用 Vue Router 保留浏览器前进记录及原表单离开保护。
export function returnWithinSite(router: Router, firstPosition: unknown, fallback: string) {
  const { back, position } = router.options.history.state ?? {}
  if (
    typeof firstPosition === 'number' &&
    typeof position === 'number' &&
    position > firstPosition &&
    typeof back === 'string' &&
    /^\/(?![/\\])/.test(back)
  ) {
    const previous = router.resolve(back)
    if (
      previous.matched.length &&
      previous.name !== 'not-found' &&
      !['/login', '/register', '/forgot-password'].includes(previous.path)
    ) {
      router.back()
      return
    }
  }
  void router.replace(fallback)
}

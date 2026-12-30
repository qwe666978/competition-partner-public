// 每个模块的第一个可用页面也是侧栏入口。子页只出现在模块内，避免在个人中心重复铺开。
type AccountSection = {
  title: string
  icon: string
  pages: [path: string, title: string][]
}

const sections: AccountSection[] = [
  {
    title: '我的赛事',
    icon: 'M6 4h12v4c0 5-3 8-6 8s-6-3-6-8z M6 6H3v2c0 3 2 5 5 5m10-7h3v2c0 3-2 5-5 5 M12 16v4m-4 0h8',
    pages: [
      ['/account/competition-favorites', '我的收藏'],
      ['/account/competition-drafts', '赛事草稿'],
      ['/account/competition-leads', '赛事线索'],
    ],
  },
  {
    title: '我的团队',
    icon: 'M13 8a4 4 0 1 1-8 0 4 4 0 0 1 8 0 M2 20v-1c0-3 3-5 7-5s7 2 7 5v1 M16 4a4 4 0 0 1 0 8m2 3c2 .6 4 2 4 5',
    pages: [
      ['/account/teams', '队长管理'],
      ['/account/team-memberships', '成员记录'],
      ['/account/team-applications', '入队申请'],
      ['/account/team-invitations', '组队邀请'],
      ['/account/captain-transfers', '队长交接'],
    ],
  },
  {
    title: '岗位推荐',
    icon: 'M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0 M16 8l-2.5 5.5L8 16l2.5-5.5z',
    pages: [
      ['/account/recommendations', '合作推荐'],
      ['/account/matching-candidates', '待确认岗位'],
    ],
  },
  {
    title: '合作资料',
    icon: 'M4 7h4m4 0h8M4 17h8m4 0h4 M12 7a2 2 0 1 1-4 0 2 2 0 0 1 4 0 M16 17a2 2 0 1 1-4 0 2 2 0 0 1 4 0',
    pages: [['/account/matching-setup', '匹配资料与授权']],
  },
  {
    title: '履历与评价',
    icon: 'M6 3h8l5 5v11a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z M13 3v6h6 M8 13h7m-7 4h5',
    pages: [
      ['/account/experiences', '参赛经历'],
      ['/account/reviews', '合作评价'],
      ['/account/resume-publication', '公开履历设置'],
    ],
  },
  {
    title: '消息与反馈',
    icon: 'M20 4H4a1 1 0 0 0-1 1v12a1 1 0 0 0 1 1h4v3l5-3h7a1 1 0 0 0 1-1V5a1 1 0 0 0-1-1z M8 9h8m-8 4h5',
    pages: [
      ['/notifications', '站内通知'],
      ['/account/reminders', '提醒设置'],
      ['/account/reports', '举报记录'],
    ],
  },
]

const review: AccountSection = {
  title: '审核工作台',
  icon: 'M12 3 4 6v5c0 5 4 8 8 10 4-2 8-5 8-10V6z M8 12l3 3 5-6',
  pages: [['/admin/overview', '审核工作台']],
}

export function accountSections(paths: Set<string>, canReview = false) {
  return (canReview ? [...sections, review] : sections)
    .map((section) => ({
      ...section,
      pages: section.pages.filter(([path]) => paths.has(path)),
    }))
    .filter((section) => section.pages.length)
    .map((section) => ({
      ...section,
      entry: section.pages[0]![0],
      title:
        section.pages.length === 1 && section.pages[0]![0] === '/notifications'
          ? '站内通知'
          : section.title,
    }))
}

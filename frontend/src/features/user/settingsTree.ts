import type { RouteLocationNormalizedLoaded } from 'vue-router'

export type Setting = {
  title: string
  path: string
  child?: Setting
}

export type SettingsGroup = { name: string; links: Setting[] }

function setting(title: string, suffix = '', child?: Setting): Setting {
  return { title, path: '/account' + (suffix ? '/' + suffix : ''), child }
}

// 每一项只有一个位置。子页挂在所属功能下，禁止按当前路由往同级插入链接。
const sections: SettingsGroup[] = [
  {
    name: '个人设置',
    links: [
      setting('基本资料'),
      setting('账号安全', 'security', setting('恢复与停用', 'security/recovery')),
      setting('被发现设置', 'discovery-settings'),
      setting('邀请接收设置', 'invitation-settings'),
    ],
  },
  {
    name: '合作资料',
    links: [
      setting('资料与授权总览', 'matching-setup'),
      setting('技能、时间与偏好', 'matching-profile'),
      setting('匹配字段授权', 'matching-consent'),
      setting('个人合作方式', 'personal-cooperation', setting('个人接受城市', 'personal-location')),
      setting('同领域经验', 'experience-matching-settings'),
    ],
  },
  {
    name: '体育',
    links: [
      setting('运动意愿与授权', 'personal-sport'),
      setting('运动位置', 'sport-positions', setting('位置授权', 'sport-position-matching')),
      setting('运动水平', 'sport-levels', setting('水平授权', 'sport-level-matching')),
      setting('可达场地', 'sport-venues', setting('场地授权', 'sport-venue-matching')),
      setting('时间授权', 'sport-time-matching'),
      setting('体育推荐摘要授权', 'recommendation-sharing'),
    ],
  },
  {
    name: '电竞',
    links: [
      setting('游戏意愿', 'personal-game', setting('游戏授权', 'game-matching')),
      setting('游戏平台', 'game-platforms', setting('平台授权', 'game-platform-matching')),
      setting('游戏区服', 'game-regions', setting('区服授权', 'game-region-matching')),
      setting('位置与赛季段位', 'game-profile', setting('推荐授权', 'game-profile?tab=access')),
    ],
  },
]

// 只根据已注册路由和功能开关筛一次，不根据当前页增减入口。
export function settingsTree(paths: Set<string>, esports: boolean): SettingsGroup[] {
  const available = (item: Setting) => paths.has(item.path.split('?')[0]!)
  return sections
    .filter((group) => esports || group.name !== '电竞')
    .map((group) => ({
      name: group.name,
      links: group.links
        .filter(available)
        .map((item) =>
          item.child && !available(item.child) ? { title: item.title, path: item.path } : item,
        ),
    }))
    .filter((group) => group.links.length)
}

export function settingsTrail(
  groups: SettingsGroup[],
  route: Pick<RouteLocationNormalizedLoaded, 'path' | 'query'>,
) {
  const path =
    route.path === '/account/game-profile' && route.query.tab === 'access'
      ? route.path + '?tab=access'
      : route.path
  for (const group of groups) {
    for (const item of group.links) {
      if (item.path === path) return { current: item, parent: undefined, group: group.name }
      if (item.child?.path === path) return { current: item.child, parent: item, group: group.name }
    }
  }
}

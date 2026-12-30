import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { readPreview } from './api'
import { esportsEnabled } from '../../release/features'

import Page from './MatchingPreviewPage.vue'
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  readPreview: vi.fn(),
}))
const wrappers: VueWrapper[] = []
const preview = {
  teamId: '11',
  recruitmentVersion: 3,
  positionCode: 'DEV',
  evaluatedAt: '2026-11-20T00:00:00Z',
  ruleVersion: 'rule-v1',
  status: 'NEEDS_CONFIRMATION' as const,
  message: '部分条件待确认',
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(readPreview).mockResolvedValue({ ...preview })
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(signedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn)
    session.user = {
      id: '1',
      email: 'schedule@example.test',
      nickname: '测试',
      school: null,
      major: null,
      cityCode: null,
      bio: null,
      background: null,
      visibility: 'PRIVATE',
      discoverable: false,
      version: 0,
      emailVerified: false,
      roles: ['USER'],
    }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/test/:id/:code', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>测试页面</p>' } },
    ],
  })
  await router.push('/test/11/DEV?expectedRecruitmentVersion=3')
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
it('guest never requests private preview', async () => {
  const { w } = await setup(false)
  expect(readPreview).not.toHaveBeenCalled()
  expect(w.text()).toContain('登录后继续')
})
it.each(['NEEDS_CONFIRMATION', 'EXCLUDED', 'DOMAIN_UNSUPPORTED'] as const)(
  'renders only supported state %s with ordinary navigation',
  async (status) => {
    vi.mocked(readPreview).mockResolvedValue({ ...preview, status })
    const { w } = await setup()
    expect(w.find('[aria-label="当前岗位预览结果"]').exists()).toBe(true)
    expect(w.text()).toContain('当前没有匹配总分')
    expect(w.find('form').exists()).toBe(false)
    expect(w.find('a[href="/teams"]').exists()).toBe(true)
  },
)
it.each([401, 403, 404, 409, 429, 500])(
  'failed reread %i hides old result, no auto retry',
  async (status) => {
    const { w } = await setup()
    vi.mocked(readPreview).mockRejectedValueOnce(
      new ApiError(status, { code: 'TEST', message: '受控读取失败' }),
    )
    await w.get('button').trigger('click')
    await flushPromises()
    expect(w.find('[aria-label="当前岗位预览结果"]').exists()).toBe(false)
    expect(readPreview).toHaveBeenCalledTimes(2)
    if (status === 429) expect(w.text()).toContain('页面不会自动重试')
  },
)
it.each(['route', 'account', 'session', 'logout'])(
  'late response does not leak across %s',
  async (kind) => {
    let resolve!: (v: typeof preview) => void
    vi.mocked(readPreview).mockReturnValueOnce(
      new Promise((r) => {
        resolve = r
      }),
    )
    const { w, session, router } = await setup()
    if (kind === 'route') await router.push('/test/12/DEV?expectedRecruitmentVersion=4')
    if (kind === 'account') session.user = { ...session.user!, id: '2' }
    if (kind === 'session') session.authGeneration++
    if (kind === 'logout') session.user = null
    await flushPromises()
    resolve({ ...preview, message: '旧私有内容' })
    await flushPromises()
    expect(w.text()).not.toContain('旧私有内容')
  },
)
it('bad route does not request a preview', async () => {
  const { router } = await setup()
  vi.mocked(readPreview).mockClear()
  await router.push('/test/11/DEV?expectedRecruitmentVersion=3&userId=2')
  await flushPromises()
  expect(readPreview).not.toHaveBeenCalled()
})
it('只有资料总览和推荐入口，不在岗位预览重复列出个人设置', async () => {
  const { w } = await setup()
  expect(w.find('a[href="/account/game-platform-matching"]').exists()).toBe(false)
  expect(w.find('a[href="/account/game-region-matching"]').exists()).toBe(false)
  expect(w.text()).not.toContain('区服')
  expect(w.find('a[href="/account/game-matching"]').exists()).toBe(false)
  expect(w.findAll('.preview-links a').map((a) => a.attributes('href'))).toEqual([
    '/teams/11',
    '/account/matching-setup',
    '/account/recommendations',
  ])
  expect(w.text()).toContain('填写资料不会自动允许匹配使用')
  expect(w.text()).toContain('修改后需返回重新读取预览')
  expect(w.find('input').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(false)
  expect(readPreview).toHaveBeenCalledTimes(1)
})
it('已开放电竞时仍说明实际的游戏和区服核对范围', async () => {
  esportsEnabled.value = true
  try {
    const { w } = await setup()
    expect(w.text()).toContain('区服仅在游戏及平台条件均相符后核对')
    expect(w.text()).toContain('不推断跨平台互通')
  } finally {
    esportsEnabled.value = false
  }
})
it('guest does not see private settings links or grant guidance', async () => {
  const { w } = await setup(false)
  expect(w.find('a[href^="/account/"]').exists()).toBe(false)
  expect(w.find('.preview-privacy-note').exists()).toBe(false)
  expect(w.find('a[href="/account/game-platform-matching"]').exists()).toBe(false)
  expect(w.find('a[href="/account/game-region-matching"]').exists()).toBe(false)
  expect(w.find('a[href="/account/game-matching"]').exists()).toBe(false)
  expect(w.find('a[href="/account/personal-sport"]').exists()).toBe(false)
  expect(w.find('a[href="/account/sport-position-matching"]').exists()).toBe(false)
  expect(w.find('a[href="/account/sport-level-matching"]').exists()).toBe(false)
  expect(w.find('a[href="/account/sport-time-matching"]').exists()).toBe(false)
  expect(w.text()).not.toContain('填写意愿不会自动允许匹配使用')
})

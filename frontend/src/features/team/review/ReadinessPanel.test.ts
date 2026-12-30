import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { mount, flushPromises } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { recruitmentReviewApi, type RecruitmentReadiness } from './api'
import Panel from './ReadinessPanel.vue'
vi.mock('./api', () => ({ recruitmentReviewApi: { readiness: vi.fn() } }))
const result: RecruitmentReadiness = {
  submissionId: '71',
  reviewVersion: 2,
  teamVersion: 7,
  evaluatedAt: '2026-11-12T00:00:00Z',
  automaticChecksPassed: true,
  manualChecksRequired: true,
  issues: [],
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(recruitmentReviewApi.readiness).mockResolvedValue(structuredClone(result))
})
function setup(roles: string[] | null = ['USER', 'MODERATOR']) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (roles)
    session.user = {
      id: '1',
      email: 'test@example.test',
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
      roles,
    }
  const w = mount(Panel, {
    props: { id: '71', reviewVersion: 2, submittedVersion: 7 },
    global: { plugins: [pinia] },
  })
  return { w, session }
}
async function check(w: ReturnType<typeof setup>['w']) {
  await w.get('button').trigger('click')
  await flushPromises()
}
it('never automatically checks on mount', () => {
  const { w } = setup()
  expect(recruitmentReviewApi.readiness).not.toHaveBeenCalled()
  expect(w.text()).toContain('仍需人工审查')
  w.unmount()
})
it('explains unavailable venue references without claiming review approval', async () => {
  vi.mocked(recruitmentReviewApi.readiness).mockResolvedValue({
    ...result,
    automaticChecksPassed: false,
    issues: ['SPORT_VENUE_UNAVAILABLE'],
  })
  const { w } = setup()
  await check(w)
  expect(w.text()).toContain('团队城市或场地已停用、不可用或不适用')
  expect(w.text()).not.toContain('本次自动检查未发现问题')
  w.unmount()
})
it('passing conditions do not approve, confirm or create a form', async () => {
  const { w } = setup()
  await check(w)
  expect(w.text()).toContain('本次自动检查未发现问题')
  expect(w.text()).toContain('不能作为批准凭证')
  expect(w.find('form').exists()).toBe(false)
  expect(w.find('input').exists()).toBe(false)
  expect(recruitmentReviewApi.readiness).toHaveBeenCalledWith('71')
  w.unmount()
})
it('explains known issues without rendering arbitrary codes as HTML', async () => {
  vi.mocked(recruitmentReviewApi.readiness).mockResolvedValue({
    ...result,
    automaticChecksPassed: false,
    issues: ['SOURCE_NOT_PUBLIC', 'SKILL_UNAVAILABLE', '<img src=x>', 'constructor'],
  })
  const { w } = setup()
  await check(w)
  expect(w.text()).toContain('关联赛事当前不可公开读取')
  expect(w.text()).toContain('岗位引用的技能已停用')
  expect(w.text()).toContain('未识别的检查项')
  expect(w.find('img').exists()).toBe(false)
  w.unmount()
})
it('failed recheck removes an old success and can recover after 429', async () => {
  const { w } = setup()
  await check(w)
  vi.mocked(recruitmentReviewApi.readiness).mockRejectedValueOnce(
    new ApiError(429, { code: 'RATE_LIMITED', message: '请稍后重试' }),
  )
  await check(w)
  expect(w.text()).not.toContain('本次自动检查未发现问题')
  expect(w.text()).toContain('请稍后重试')
  await check(w)
  expect(w.text()).toContain('本次自动检查未发现问题')
  w.unmount()
})
it('does not issue simultaneous duplicate checks', async () => {
  let resolve!: (v: RecruitmentReadiness) => void
  vi.mocked(recruitmentReviewApi.readiness).mockReturnValue(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w } = setup()
  await check(w)
  await check(w)
  expect(recruitmentReviewApi.readiness).toHaveBeenCalledTimes(1)
  resolve(result)
  await flushPromises()
  w.unmount()
})
it('identity switch drops late private results', async () => {
  let resolve!: (v: RecruitmentReadiness) => void
  vi.mocked(recruitmentReviewApi.readiness).mockReturnValue(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w, session } = setup()
  await check(w)
  session.user = { ...session.user!, id: '2' }
  await flushPromises()
  resolve(result)
  await flushPromises()
  expect(w.text()).not.toContain('本次自动检查未发现问题')
  w.unmount()
})
it('route target changes discard previous results', async () => {
  let resolve!: (v: RecruitmentReadiness) => void
  vi.mocked(recruitmentReviewApi.readiness).mockReturnValue(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w } = setup()
  await check(w)
  await w.setProps({ id: '72' })
  resolve(result)
  await flushPromises()
  expect(w.text()).not.toContain('本次自动检查未发现问题')
  w.unmount()
})
it('ordinary users, guests and disabled parent cannot send checks', async () => {
  for (const roles of [null, ['USER']]) {
    const { w } = setup(roles)
    await check(w)
    w.unmount()
  }
  const { w } = setup()
  await w.setProps({ disabled: true })
  await check(w)
  expect(recruitmentReviewApi.readiness).not.toHaveBeenCalled()
  w.unmount()
})
it('401/403/404 emit a parent privacy invalidation event', async () => {
  for (const status of [401, 403, 404]) {
    vi.mocked(recruitmentReviewApi.readiness).mockRejectedValue(
      new ApiError(status, { code: 'DENIED', message: '不可访问' }),
    )
    const { w } = setup()
    await check(w)
    expect(w.emitted('unavailable')).toEqual([[status, '不可访问']])
    expect(w.text()).not.toContain('本次自动检查未发现问题')
    w.unmount()
  }
})
it('mismatched versions or missing manual flag cannot be shown as success', async () => {
  for (const patch of [
    { submissionId: '72' },
    { reviewVersion: 3 },
    { teamVersion: 8 },
    { manualChecksRequired: false },
  ]) {
    vi.mocked(recruitmentReviewApi.readiness).mockResolvedValue({ ...result, ...patch })
    const { w } = setup()
    await check(w)
    expect(w.text()).toContain('检查结果需重新核对')
    expect(w.text()).not.toContain('本次自动检查未发现问题')
    w.unmount()
  }
})
it('unmounted panel never emits late failures', async () => {
  let reject!: (v: unknown) => void
  vi.mocked(recruitmentReviewApi.readiness).mockReturnValue(
    new Promise((_, fail) => {
      reject = fail
    }),
  )
  const { w } = setup()
  await check(w)
  w.unmount()
  reject(new ApiError(404, { code: 'NOT_FOUND', message: '已结束' }))
  await flushPromises()
  expect(w.emitted('unavailable')).toBeUndefined()
})
it('same account new session invalidates an earlier check', async () => {
  const { w, session } = setup()
  await check(w)
  session.authGeneration++
  await flushPromises()
  expect(w.text()).not.toContain('本次自动检查未发现问题')
  w.unmount()
})

it('describes a disabled game without treating it as a missing declaration', async () => {
  vi.mocked(recruitmentReviewApi.readiness).mockResolvedValue({
    ...result,
    automaticChecksPassed: false,
    issues: ['GAME_UNAVAILABLE'],
  })
  const { w } = setup()
  await check(w)
  expect(w.text()).toContain('团队游戏当前已停用、不可用或不适用')
  expect(w.text()).not.toContain('本次自动检查未发现问题')
  w.unmount()
})

it('describes unavailable regions without revealing private choices', async () => {
  vi.mocked(recruitmentReviewApi.readiness).mockResolvedValue({
    ...result,
    automaticChecksPassed: false,
    issues: ['GAME_REGION_UNAVAILABLE'],
  })
  const { w } = setup()
  await check(w)
  expect(w.text()).toContain('团队区服当前已停用、不可用或与平台不一致')
  expect(w.text()).not.toContain('本次自动检查未发现问题')
  w.unmount()
})

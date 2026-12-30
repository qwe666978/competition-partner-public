import { beforeEach, it, expect, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { recruitmentReviewApi, type RecruitmentReviewItem } from './api'
import { snapshot } from '../submissions/testFixtures'
import Queue from './RecruitmentReviewQueuePage.vue'
import Detail from './RecruitmentReviewDetailPage.vue'
vi.mock('./api', () => ({
  recruitmentReviewApi: {
    queue: vi.fn(),
    detail: vi.fn(),
    claim: vi.fn(),
    reject: vi.fn(),
    readiness: vi.fn(),
    approve: vi.fn(),
  },
}))
const root = '/admin/team-recruitment-submissions'
const item: RecruitmentReviewItem = {
  id: '71',
  teamId: '11',
  scopeId: '21',
  name: '历史团队',
  submittedVersion: 2,
  reviewVersion: 1,
  claimed: false,
  createdAt: snapshot.createdAt,
}
const receipt = { id: '71', reviewVersion: 2, state: 'PENDING', claimed: true }
const detail = { snapshot, reviewVersion: 2, claimedAt: snapshot.createdAt }
const pageData = (claimed = false, total = 1) => ({
  items: [{ ...item, claimed }],
  page: 1,
  size: 20,
  total,
})
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(recruitmentReviewApi.queue).mockResolvedValue(pageData())
  vi.mocked(recruitmentReviewApi.approve).mockResolvedValue({
    id: '71',
    reviewVersion: 3,
    teamVersion: 3,
    state: 'APPROVED',
  })
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue(structuredClone(detail))
  vi.mocked(recruitmentReviewApi.claim).mockResolvedValue(receipt)
  vi.mocked(recruitmentReviewApi.reject).mockResolvedValue({
    id: '71',
    reviewVersion: 3,
    state: 'REJECTED',
  })
})
async function setup(isDetail = false, roles: string[] | null = ['USER', 'MODERATOR']) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (roles)
    session.user = {
      id: '1',
      email: 'ui@example.test',
      nickname: '审核演示',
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
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: root, component: Queue },
      { path: `${root}/:id`, component: Detail },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页面</p>' } },
    ],
  })
  await router.push(root + (isDetail ? '/71' : ''))
  await router.isReady()
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { w, session, router }
}
type Wrapper = Awaited<ReturnType<typeof setup>>['w']
const button = (w: Wrapper, text: string) => w.findAll('button').find((b) => b.text() === text)!
async function claim(w: Wrapper) {
  await button(w, '领取并查阅').trigger('click')
  await flushPromises()
}
async function refresh(w: Wrapper) {
  await button(w, '刷新招募队列').trigger('click')
  await flushPromises()
}
it('guests request neither private queue nor snapshot', async () => {
  for (const detail of [false, true]) {
    const { w } = await setup(detail, null)
    expect(w.text()).toContain('登录后继续')
    w.unmount()
  }
  expect(recruitmentReviewApi.queue).not.toHaveBeenCalled()
  expect(recruitmentReviewApi.detail).not.toHaveBeenCalled()
})
it('ordinary users cannot read either staff page', async () => {
  for (const detail of [false, true]) {
    const { w } = await setup(detail, ['USER'])
    expect(w.text()).toContain('没有此页面的操作权限')
    w.unmount()
  }
  expect(recruitmentReviewApi.queue).not.toHaveBeenCalled()
  expect(recruitmentReviewApi.detail).not.toHaveBeenCalled()
})
it('empty queue explains availability without a claim button', async () => {
  vi.mocked(recruitmentReviewApi.queue).mockResolvedValue({
    items: [],
    page: 1,
    size: 20,
    total: 0,
  })
  const { w } = await setup()
  expect(w.text()).toContain('暂无可领取的招募任务')
  expect(button(w, '领取并查阅')).toBeUndefined()
  w.unmount()
})
it('summary escapes HTML and claim submits reviewVersion rather than submittedVersion', async () => {
  vi.mocked(recruitmentReviewApi.queue).mockResolvedValue({
    ...pageData(),
    items: [{ ...item, name: '<img src=x>历史团队' }],
  })
  const { w, router } = await setup()
  expect(w.text()).toContain('<img src=x>历史团队')
  expect(w.find('img').exists()).toBe(false)
  expect(w.text()).not.toContain('历史目标')
  expect(recruitmentReviewApi.detail).not.toHaveBeenCalled()
  await claim(w)
  expect(recruitmentReviewApi.claim).toHaveBeenCalledWith(
    '71',
    { expectedVersion: 1 },
    expect.any(String),
  )
  expect(router.currentRoute.value.path).toBe(`${root}/71`)
  expect(w.text()).toContain('历史目标')
  w.unmount()
})
it('already assigned rows link directly without another claim', async () => {
  vi.mocked(recruitmentReviewApi.queue).mockResolvedValue(pageData(true))
  const { w } = await setup(false, ['USER', 'ADMIN'])
  expect(button(w, '领取并查阅')).toBeUndefined()
  await w
    .findAll('a')
    .find((a) => a.text() === '查看领取快照')!
    .trigger('click')
  await flushPromises()
  expect(w.text()).toContain('已领取的招募快照 #71')
  expect(recruitmentReviewApi.claim).not.toHaveBeenCalled()
  w.unmount()
})
it('unsafe versions cannot bypass the action guard', async () => {
  vi.mocked(recruitmentReviewApi.queue).mockResolvedValue({
    ...pageData(),
    items: [{ ...item, reviewVersion: Number.MAX_SAFE_INTEGER + 1 }],
  })
  const { w } = await setup()
  expect(button(w, '领取并查阅').attributes('disabled')).toBeDefined()
  await claim(w)
  expect(recruitmentReviewApi.claim).not.toHaveBeenCalled()
  w.unmount()
})
it('unknown result reuses the original request key', async () => {
  vi.mocked(recruitmentReviewApi.claim).mockRejectedValueOnce(new Error('offline'))
  const { w } = await setup()
  await claim(w)
  const key = vi.mocked(recruitmentReviewApi.claim).mock.calls[0]![2]
  await claim(w)
  expect(vi.mocked(recruitmentReviewApi.claim).mock.calls[1]![2]).toBe(key)
  w.unmount()
})
it('busy claim prevents duplicate posts', async () => {
  let resolve!: (v: typeof receipt) => void
  vi.mocked(recruitmentReviewApi.claim).mockReturnValue(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w } = await setup()
  await claim(w)
  await claim(w)
  expect(recruitmentReviewApi.claim).toHaveBeenCalledTimes(1)
  resolve(receipt)
  await flushPromises()
  w.unmount()
})
it('409 requires explicit reread before more actions', async () => {
  vi.mocked(recruitmentReviewApi.claim).mockRejectedValue(
    new ApiError(409, { code: 'RECRUITMENT_REVIEW_CONFLICT', message: '版本已变化' }),
  )
  const { w } = await setup()
  await claim(w)
  await claim(w)
  expect(recruitmentReviewApi.claim).toHaveBeenCalledTimes(1)
  expect(w.text()).toContain('刷新队列确认当前分配')
  vi.mocked(recruitmentReviewApi.queue).mockResolvedValue(pageData(true))
  await refresh(w)
  expect(w.text()).not.toContain('领取状态已变化')
  expect(button(w, '领取并查阅')).toBeUndefined()
  w.unmount()
})
it('401 action hides cached summaries and offers login', async () => {
  vi.mocked(recruitmentReviewApi.claim).mockRejectedValue(
    new ApiError(401, { code: 'SESSION_REVOKED', message: '重新登录' }),
  )
  const { w } = await setup()
  await claim(w)
  expect(w.find('table').exists()).toBe(false)
  expect(w.text()).not.toContain('历史团队')
  expect(w.text()).toContain('重新登录')
  w.unmount()
})
it('403 or 404 action hides private rows', async () => {
  for (const status of [403, 404]) {
    vi.mocked(recruitmentReviewApi.claim).mockRejectedValue(
      new ApiError(status, { code: 'DENIED', message: '不可访问' }),
    )
    const { w } = await setup()
    await claim(w)
    expect(w.find('table').exists()).toBe(false)
    expect(w.text()).not.toContain('历史团队')
    w.unmount()
  }
})
it('successful claim with rejected navigation is never posted again', async () => {
  const { w, router } = await setup()
  vi.spyOn(router, 'push').mockRejectedValueOnce(new Error('chunk unavailable'))
  await claim(w)
  expect(w.text()).toContain('领取已保存，但页面未能打开')
  expect(w.find('.el-alert--warning').exists()).toBe(true)
  expect(button(w, '领取并查阅')).toBeUndefined()
  expect(recruitmentReviewApi.claim).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('cancelled navigation preserves receipt and recovery link', async () => {
  const { w, router } = await setup()
  router.beforeEach((to) => (to.path === `${root}/71` ? false : true))
  await claim(w)
  expect(w.text()).toContain('领取已保存，但页面未能打开')
  expect(w.findAll('a').some((a) => a.text() === '查看已领取快照 #71')).toBe(true)
  expect(button(w, '领取并查阅')).toBeUndefined()
  w.unmount()
})
it('losing reviewer role discards a late claim result', async () => {
  let resolve!: (v: typeof receipt) => void
  vi.mocked(recruitmentReviewApi.claim).mockReturnValue(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w, session, router } = await setup()
  await claim(w)
  session.user = { ...session.user!, roles: ['USER'] }
  await flushPromises()
  resolve(receipt)
  await flushPromises()
  expect(w.text()).toContain('没有此页面的操作权限')
  expect(w.text()).not.toContain('已领取，正在打开')
  expect(router.currentRoute.value.path).toBe(root)
  w.unmount()
})
it('switching identity discards a late private queue response', async () => {
  let resolve!: (v: Awaited<ReturnType<typeof recruitmentReviewApi.queue>>) => void
  vi.mocked(recruitmentReviewApi.queue).mockReturnValueOnce(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w, session } = await setup()
  vi.mocked(recruitmentReviewApi.queue).mockResolvedValue({
    items: [],
    page: 1,
    size: 20,
    total: 0,
  })
  session.user = { ...session.user!, id: '2' }
  await flushPromises()
  resolve(pageData())
  await flushPromises()
  expect(w.text()).not.toContain('历史团队')
  expect(w.text()).toContain('暂无可领取的招募任务')
  w.unmount()
})
it('pagination requests the selected page', async () => {
  vi.mocked(recruitmentReviewApi.queue).mockResolvedValue(pageData(false, 21))
  const { w } = await setup()
  await button(w, '下一页').trigger('click')
  await flushPromises()
  expect(recruitmentReviewApi.queue).toHaveBeenLastCalledWith(2)
  expect(w.text()).toContain('第 2 页 · 共 21 条')
  w.unmount()
})
it('detail renders immutable fields and never preconfirms rejection', async () => {
  const { w } = await setup(true)
  expect(w.text()).toContain('历史技能名（艺术设计）')
  expect(w.text()).toContain('历史岗位 · 3 人 · 队长主岗位')
  expect(w.text()).toContain('<img src=x onerror=alert(1)>历史目标')
  expect(w.find('img').exists()).toBe(false)
  expect(w.get('#recruitment-reject-confirm').element).toHaveProperty('checked', false)
  expect(recruitmentReviewApi.reject).not.toHaveBeenCalled()
  expect(recruitmentReviewApi.queue).not.toHaveBeenCalled()
  w.unmount()
})
it('missing game snapshot is not treated as unknown and blocks both decisions', async () => {
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue({
    ...detail,
    snapshot: { ...snapshot, gameRequirement: undefined },
  })
  const { w } = await setup(true)
  expect(w.text()).toContain('游戏要求快照未能完整读取')
  expect(w.find('#recruitment-approve-form').exists()).toBe(false)
  expect(w.find('#recruitment-reject-form').exists()).toBe(false)
  expect(recruitmentReviewApi.approve).not.toHaveBeenCalled()
  w.unmount()
})
it('missing sport snapshot is not treated as an unfilled declaration and blocks decisions', async () => {
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue({
    ...detail,
    snapshot: { ...snapshot, sportRequirement: undefined },
  })
  const { w } = await setup(true)
  expect(w.text()).toContain('运动项目快照未能完整读取')
  expect(w.find('#recruitment-approve-form').exists()).toBe(false)
  expect(w.find('#recruitment-reject-form').exists()).toBe(false)
  expect(recruitmentReviewApi.approve).not.toHaveBeenCalled()
  w.unmount()
})
it('missing venue snapshot is not treated as unknown and prevents both decisions', async () => {
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue({
    ...detail,
    snapshot: { ...snapshot, sportVenueRequirement: undefined },
  })
  const { w } = await setup(true)
  expect(w.text()).toContain('团队场地快照未能完整读取')
  expect(w.find('#recruitment-approve-form').exists()).toBe(false)
  expect(w.find('#recruitment-reject-form').exists()).toBe(false)
  expect(recruitmentReviewApi.approve).not.toHaveBeenCalled()
  w.unmount()
})
it('reviewer sees frozen venue names escaped without reading the current private draft', async () => {
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue({
    ...detail,
    snapshot: {
      ...snapshot,
      sportVenueRequirement: {
        mode: 'SELECTED',
        city: { id: '101', regionName: '合成地区', cityName: '送审城', enabled: true },
        venues: [{ id: '201', code: 'SYNTH_V', name: '<em>送审场地</em>', enabled: true }],
      },
    },
  })
  const { w } = await setup(true)
  expect(w.text()).toContain('送审城')
  expect(w.text()).toContain('<em>送审场地</em>')
  expect(w.find('em').exists()).toBe(false)
  expect(w.text()).toContain('提交时启用不代表当前仍启用')
  w.unmount()
})
it('shows frozen schedule without reading a current draft', async () => {
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue({
    ...detail,
    snapshot: {
      ...snapshot,
      schedule: {
        timeZone: 'Asia/Shanghai',
        availability: [
          { weekday: 1, startMinute: 1140, endMinute: 1440, validFrom: null, validTo: null },
        ],
      },
    },
  })
  const { w } = await setup(true)
  expect(w.text()).toContain('周一 19:00～24:00')
  expect(w.text()).toContain('送审时冻结的期望窗口')
  w.unmount()
})
it('missing schedule blocks review and readiness instead of assuming empty', async () => {
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue({
    ...detail,
    snapshot: { ...snapshot, schedule: undefined as never },
  })
  const { w } = await setup(true)
  expect(w.text()).toContain('不能按未填写处理')
  expect(w.find('#recruitment-approve-form').exists()).toBe(false)
  expect(w.find('#recruitment-reject-form').exists()).toBe(false)
  expect(w.findComponent({ name: 'ReadinessPanel' }).props('disabled')).toBe(true)
  w.unmount()
})
it('renders frozen matching choices without reading the current draft', async () => {
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue({
    ...detail,
    snapshot: { ...snapshot, matching: { goals: ['AWARD'], cooperationPreferences: ['ASYNC'] } },
  })
  const { w } = await setup(true)
  expect(w.text()).toContain('争取奖项')
  expect(w.text()).toContain('接受异步协作')
  expect(w.text()).toContain('送审时冻结')
  w.unmount()
})
it('malformed matching snapshot blocks all review decisions and readiness', async () => {
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue({
    ...detail,
    snapshot: { ...snapshot, matching: undefined as never },
  })
  const { w } = await setup(true)
  expect(w.text()).toContain('不能按未填写处理')
  expect(w.find('#recruitment-approve-form').exists()).toBe(false)
  expect(w.find('#recruitment-reject-form').exists()).toBe(false)
  expect(w.findComponent({ name: 'ReadinessPanel' }).props('disabled')).toBe(true)
  expect(recruitmentReviewApi.approve).not.toHaveBeenCalled()
  expect(recruitmentReviewApi.reject).not.toHaveBeenCalled()
  w.unmount()
})
it('withdrawn task reread hides previously returned snapshot', async () => {
  const { w } = await setup(true)
  vi.mocked(recruitmentReviewApi.detail).mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '任务不可用' }),
  )
  await button(w, '重新读取领取快照').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('未找到可访问的资料')
  expect(w.find('.recruitment-snapshot').exists()).toBe(false)
  expect(w.text()).not.toContain('历史团队')
  w.unmount()
})
it('late snapshot cannot replace a newer route', async () => {
  let resolve!: (v: typeof detail) => void
  vi.mocked(recruitmentReviewApi.detail).mockReturnValueOnce(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w, router } = await setup(true)
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue({
    ...detail,
    snapshot: { ...snapshot, id: '72', name: '新任务' },
  })
  await router.push(`${root}/72`)
  await flushPromises()
  resolve(detail)
  await flushPromises()
  expect(w.text()).toContain('新任务')
  expect(w.text()).not.toContain('历史团队')
  w.unmount()
})
it('failed queue read can recover without fabricated task data', async () => {
  vi.mocked(recruitmentReviewApi.queue).mockRejectedValueOnce(new Error('offline'))
  const { w } = await setup()
  expect(w.find('table').exists()).toBe(false)
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(w.find('table').exists()).toBe(true)
  w.unmount()
})
it('logout hides a late private snapshot', async () => {
  let resolve!: (v: typeof detail) => void
  vi.mocked(recruitmentReviewApi.detail).mockReturnValueOnce(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w, session } = await setup(true)
  session.user = null
  await flushPromises()
  resolve(detail)
  await flushPromises()
  expect(w.text()).toContain('登录后继续')
  expect(w.text()).not.toContain('历史团队')
  w.unmount()
})
it('precheck never changes rejection input or confirmation and is cleared on reread', async () => {
  vi.mocked(recruitmentReviewApi.readiness).mockResolvedValue({
    submissionId: '71',
    reviewVersion: 2,
    teamVersion: 2,
    evaluatedAt: snapshot.createdAt,
    automaticChecksPassed: true,
    manualChecksRequired: true,
    issues: [],
  })
  const { w } = await setup(true)
  await w.get('#recruitment-reject-reason').setValue('保留人工意见')
  await button(w, '检查当前自动条件').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('本次自动检查未发现问题')
  expect(w.get('#recruitment-reject-confirm').element).toHaveProperty('checked', false)
  expect(w.get('#recruitment-reject-reason').element).toHaveProperty('value', '保留人工意见')
  expect(recruitmentReviewApi.reject).not.toHaveBeenCalled()
  await button(w, '重新读取领取快照').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain('本次自动检查未发现问题')
  expect(recruitmentReviewApi.readiness).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('task closure reported by precheck hides the entire private detail', async () => {
  vi.mocked(recruitmentReviewApi.readiness).mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '任务已结束' }),
  )
  const { w } = await setup(true)
  await button(w, '检查当前自动条件').trigger('click')
  await flushPromises()
  expect(w.find('.recruitment-snapshot').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('未找到可访问的资料')
  w.unmount()
})

async function fillApproval(w: Wrapper, text = '人工核对演示，不是主办方确认') {
  await w.get('#recruitment-approve-reason').setValue(text)
  for (const box of w.findAll('#recruitment-approve-form input[type=checkbox]'))
    await box.setValue(true)
}
async function confirmApproval(w: Wrapper, text?: string) {
  await fillApproval(w, text)
  await w.get('#recruitment-approve-form').trigger('submit')
  await flushPromises()
}
it('approval requires a reason and each manual declaration without auto-checking', async () => {
  const { w } = await setup(true)
  const form = w.get('#recruitment-approve-form')
  const boxes = w.findAll('#recruitment-approve-form input[type=checkbox]')
  expect(boxes).toHaveLength(4)
  for (const box of boxes) expect(box.element).toHaveProperty('checked', false)
  await form.trigger('submit')
  await w.get('#recruitment-approve-reason').setValue('人工说明')
  for (const box of boxes) {
    await form.trigger('submit')
    expect(recruitmentReviewApi.approve).not.toHaveBeenCalled()
    await box.setValue(true)
  }
  await w.get('#recruitment-approve-reason').setValue('  ')
  await form.trigger('submit')
  expect(recruitmentReviewApi.approve).not.toHaveBeenCalled()
  w.unmount()
})
it('approval sends current review version and explains conditional visibility without rereading', async () => {
  const { w } = await setup(true)
  await confirmApproval(w, '  人工说明  ')
  expect(recruitmentReviewApi.approve).toHaveBeenCalledWith(
    '71',
    {
      expectedVersion: 2,
      reason: '人工说明',
      checks: {
        sourceChecked: true,
        eligibilityChecked: true,
        positionsChecked: true,
        contentSafetyChecked: true,
      },
    },
    expect.any(String),
  )
  expect(w.text()).toContain('审核通过已保存')
  expect(w.text()).toContain('公开展示受实时条件限制')
  expect(w.text()).toContain('不代表官方报名或主办方资格确认')
  expect(w.find('form').exists()).toBe(false)
  expect(w.find('.recruitment-snapshot').exists()).toBe(false)
  expect(recruitmentReviewApi.detail).toHaveBeenCalledTimes(1)
  expect(recruitmentReviewApi.reject).not.toHaveBeenCalled()
  w.unmount()
})
it('successful precheck never fills approval declarations or submits a decision', async () => {
  vi.mocked(recruitmentReviewApi.readiness).mockResolvedValue({
    submissionId: '71',
    reviewVersion: 2,
    teamVersion: 2,
    evaluatedAt: snapshot.createdAt,
    automaticChecksPassed: true,
    manualChecksRequired: true,
    issues: [],
  })
  const { w } = await setup(true)
  await button(w, '检查当前自动条件').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('本次自动检查未发现问题')
  for (const box of w.findAll('#recruitment-approve-form input'))
    expect(box.element).toHaveProperty('checked', false)
  expect(button(w, '保存审核通过').attributes('disabled')).toBeDefined()
  expect(recruitmentReviewApi.approve).not.toHaveBeenCalled()
  w.unmount()
})
it('uncertain approval preserves inputs and retries exactly the same idempotency key', async () => {
  vi.mocked(recruitmentReviewApi.approve).mockRejectedValueOnce(new Error('offline'))
  const { w } = await setup(true)
  await confirmApproval(w)
  const call = vi.mocked(recruitmentReviewApi.approve).mock.calls[0]!
  expect(w.get('#recruitment-approve-reason').element).toHaveProperty(
    'value',
    '人工核对演示，不是主办方确认',
  )
  await w.get('#recruitment-approve-form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(recruitmentReviewApi.approve).mock.calls[1]).toEqual(call)
  w.unmount()
})
it('changed approval text after a failure uses a new request key', async () => {
  vi.mocked(recruitmentReviewApi.approve).mockRejectedValueOnce(new Error('offline'))
  const { w } = await setup(true)
  await confirmApproval(w)
  const first = vi.mocked(recruitmentReviewApi.approve).mock.calls[0]![2]
  await confirmApproval(w, '补充人工意见')
  expect(vi.mocked(recruitmentReviewApi.approve).mock.calls[1]![2]).not.toBe(first)
  w.unmount()
})
it('approval conflict freezes both decisions, retains text and clears declarations on reread', async () => {
  vi.mocked(recruitmentReviewApi.approve).mockRejectedValueOnce(
    new ApiError(409, { code: 'RECRUITMENT_APPROVAL_CONFLICT', message: '来源已变化' }),
  )
  const { w } = await setup(true)
  await confirmApproval(w)
  expect(w.text()).toContain('状态已变化，请重新读取领取快照后再次确认')
  for (const fieldset of w.findAll('fieldset'))
    expect(fieldset.attributes('disabled')).toBeDefined()
  await w.get('#recruitment-approve-form').trigger('submit')
  await w.get('#recruitment-reject-form').trigger('submit')
  expect(recruitmentReviewApi.approve).toHaveBeenCalledTimes(1)
  expect(recruitmentReviewApi.reject).not.toHaveBeenCalled()
  await button(w, '重新读取领取快照').trigger('click')
  await flushPromises()
  expect(w.get('#recruitment-approve-reason').element).toHaveProperty(
    'value',
    '人工核对演示，不是主办方确认',
  )
  for (const box of w.findAll('#recruitment-approve-form input'))
    expect(box.element).toHaveProperty('checked', false)
  expect(button(w, '保存审核通过').attributes('disabled')).toBeDefined()
  w.unmount()
})
it.each([401, 403, 404])(
  'approval status %s hides all private content and both forms',
  async (status) => {
    vi.mocked(recruitmentReviewApi.approve).mockRejectedValueOnce(
      new ApiError(status, { code: 'NOT_AVAILABLE', message: '不可访问' }),
    )
    const { w } = await setup(true)
    await confirmApproval(w)
    expect(w.find('.recruitment-snapshot').exists()).toBe(false)
    expect(w.find('form').exists()).toBe(false)
    expect(w.text()).not.toContain('历史团队')
    w.unmount()
  },
)
it('approval rate limit shows recovery feedback without clearing manual work', async () => {
  vi.mocked(recruitmentReviewApi.approve).mockRejectedValueOnce(
    new ApiError(429, { code: 'RATE_LIMITED', message: '请稍后重试' }),
  )
  const { w } = await setup(true)
  await confirmApproval(w)
  expect(w.text()).toContain('请稍后重试')
  expect(w.find('#recruitment-approve-form').exists()).toBe(true)
  expect(w.get('#recruitment-approve-reason').element).toHaveProperty(
    'value',
    '人工核对演示，不是主办方确认',
  )
  w.unmount()
})
it.each(['identity', 'session', 'role'])(
  'late approval is discarded after %s changes',
  async (kind) => {
    let resolve!: (v: Awaited<ReturnType<typeof recruitmentReviewApi.approve>>) => void
    vi.mocked(recruitmentReviewApi.approve).mockReturnValueOnce(
      new Promise((done) => (resolve = done)),
    )
    const { w, session } = await setup(true)
    await confirmApproval(w)
    if (kind === 'identity') session.user = { ...session.user!, id: '2' }
    if (kind === 'session') session.authGeneration++
    if (kind === 'role') session.user = { ...session.user!, roles: ['USER'] }
    await flushPromises()
    resolve({ id: '71', reviewVersion: 3, teamVersion: 3, state: 'APPROVED' })
    await flushPromises()
    expect(w.text()).not.toContain('审核通过已保存')
    expect(recruitmentReviewApi.approve).toHaveBeenCalledTimes(1)
    w.unmount()
  },
)
it('route change discards a late approval and clears declarations for the next task', async () => {
  let resolve!: (v: Awaited<ReturnType<typeof recruitmentReviewApi.approve>>) => void
  vi.mocked(recruitmentReviewApi.approve).mockReturnValueOnce(
    new Promise((done) => (resolve = done)),
  )
  const { w, router } = await setup(true)
  await confirmApproval(w)
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValueOnce({
    ...detail,
    snapshot: { ...snapshot, id: '72', name: '另一任务' },
  })
  await router.push(`${root}/72`)
  await flushPromises()
  resolve({ id: '71', reviewVersion: 3, teamVersion: 3, state: 'APPROVED' })
  await flushPromises()
  expect(w.text()).toContain('另一任务')
  expect(w.text()).not.toContain('审核通过已保存')
  expect(w.get('#recruitment-approve-reason').element).toHaveProperty('value', '')
  w.unmount()
})
it('busy approval prevents repeated approval, rejection and refresh', async () => {
  let resolve!: (v: Awaited<ReturnType<typeof recruitmentReviewApi.approve>>) => void
  vi.mocked(recruitmentReviewApi.approve).mockReturnValueOnce(
    new Promise((done) => (resolve = done)),
  )
  const { w } = await setup(true)
  await w.get('#recruitment-reject-reason').setValue('驳回意见')
  await w.get('#recruitment-reject-confirm').setValue(true)
  await confirmApproval(w)
  await w.get('#recruitment-approve-form').trigger('submit')
  await w.get('#recruitment-reject-form').trigger('submit')
  await button(w, '重新读取领取快照').trigger('click')
  expect(recruitmentReviewApi.approve).toHaveBeenCalledTimes(1)
  expect(recruitmentReviewApi.reject).not.toHaveBeenCalled()
  expect(recruitmentReviewApi.detail).toHaveBeenCalledTimes(1)
  resolve({ id: '71', reviewVersion: 3, teamVersion: 3, state: 'APPROVED' })
  await flushPromises()
  w.unmount()
})
it('busy rejection prevents approval through the other form', async () => {
  let resolve!: (v: Awaited<ReturnType<typeof recruitmentReviewApi.reject>>) => void
  vi.mocked(recruitmentReviewApi.reject).mockReturnValueOnce(
    new Promise((done) => (resolve = done)),
  )
  const { w } = await setup(true)
  await fillApproval(w)
  await confirmRejection(w)
  await w.get('#recruitment-approve-form').trigger('submit')
  expect(recruitmentReviewApi.approve).not.toHaveBeenCalled()
  resolve({ id: '71', reviewVersion: 3, state: 'REJECTED' })
  await flushPromises()
  w.unmount()
})
it('overlong approval text cannot bypass the submit handler', async () => {
  const { w } = await setup(true)
  await confirmApproval(w, '长'.repeat(801))
  expect(recruitmentReviewApi.approve).not.toHaveBeenCalled()
  w.unmount()
})
async function confirmRejection(w: Wrapper, text = '需要补充岗位说明') {
  await w.get('#recruitment-reject-reason').setValue(text)
  await w.get('#recruitment-reject-confirm').setValue(true)
  await w.get('#recruitment-reject-form').trigger('submit')
  await flushPromises()
}
it('rejection requires reason and independent explicit confirmation', async () => {
  const { w } = await setup(true)
  await w.get('#recruitment-reject-form').trigger('submit')
  await w.get('#recruitment-reject-reason').setValue('补充说明')
  await w.get('#recruitment-reject-form').trigger('submit')
  expect(recruitmentReviewApi.reject).not.toHaveBeenCalled()
  await confirmRejection(w, '  补充说明  ')
  expect(recruitmentReviewApi.reject).toHaveBeenCalledWith(
    '71',
    { expectedVersion: 2, reason: '补充说明' },
    expect.any(String),
  )
  expect(w.text()).toContain('驳回已保存')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('uncertain rejection retains reason and uses the same request key', async () => {
  vi.mocked(recruitmentReviewApi.reject).mockRejectedValueOnce(new Error('offline'))
  const { w } = await setup(true)
  await confirmRejection(w)
  const key = vi.mocked(recruitmentReviewApi.reject).mock.calls[0]![2]
  expect(w.get('#recruitment-reject-reason').element).toHaveProperty('value', '需要补充岗位说明')
  await w.get('#recruitment-reject-form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(recruitmentReviewApi.reject).mock.calls[1]![2]).toBe(key)
  w.unmount()
})
it('rejection conflict retains text and requires reread and confirmation', async () => {
  vi.mocked(recruitmentReviewApi.reject).mockRejectedValue(
    new ApiError(409, { code: 'RECRUITMENT_REVIEW_CONFLICT', message: '状态变化' }),
  )
  const { w } = await setup(true)
  await confirmRejection(w)
  await w.get('#recruitment-reject-form').trigger('submit')
  expect(recruitmentReviewApi.reject).toHaveBeenCalledTimes(1)
  await button(w, '重新读取领取快照').trigger('click')
  await flushPromises()
  expect(w.get('#recruitment-reject-reason').element).toHaveProperty('value', '需要补充岗位说明')
  expect(w.get('#recruitment-reject-confirm').element).toHaveProperty('checked', false)
  w.unmount()
})
it('expired rejection hides cached private content', async () => {
  vi.mocked(recruitmentReviewApi.reject).mockRejectedValue(
    new ApiError(401, { code: 'SESSION_REVOKED', message: '重新登录' }),
  )
  const { w } = await setup(true)
  await confirmRejection(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.find('.recruitment-snapshot').exists()).toBe(false)
  expect(w.text()).not.toContain('历史团队')
  expect(w.text()).toContain('重新登录')
  w.unmount()
})
it('identity change discards a late rejection receipt', async () => {
  let resolve!: (v: { id: string; reviewVersion: number; state: string }) => void
  vi.mocked(recruitmentReviewApi.reject).mockReturnValue(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w, session } = await setup(true)
  await confirmRejection(w)
  session.user = { ...session.user!, id: '2', roles: ['USER'] }
  await flushPromises()
  resolve({ id: '71', reviewVersion: 3, state: 'REJECTED' })
  await flushPromises()
  expect(w.text()).not.toContain('驳回已保存')
  expect(w.text()).toContain('没有此页面的操作权限')
  w.unmount()
})
it('overlong reason cannot bypass the rejection submit handler', async () => {
  const { w } = await setup(true)
  await confirmRejection(w, '长'.repeat(801))
  expect(recruitmentReviewApi.reject).not.toHaveBeenCalled()
  w.unmount()
})
it('busy rejection prevents double submission', async () => {
  let resolve!: (v: { id: string; reviewVersion: number; state: string }) => void
  vi.mocked(recruitmentReviewApi.reject).mockReturnValue(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w } = await setup(true)
  await confirmRejection(w)
  await w.get('#recruitment-reject-form').trigger('submit')
  expect(recruitmentReviewApi.reject).toHaveBeenCalledTimes(1)
  resolve({ id: '71', reviewVersion: 3, state: 'REJECTED' })
  await flushPromises()
  w.unmount()
})
it('saved rejection shows receipt without rereading a now-closed detail', async () => {
  const { w } = await setup(true)
  vi.mocked(recruitmentReviewApi.detail).mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '已关闭' }),
  )
  await confirmRejection(w)
  expect(recruitmentReviewApi.detail).toHaveBeenCalledTimes(1)
  expect(w.find('.el-alert--success').exists()).toBe(true)
  expect(w.find('.recruitment-snapshot').exists()).toBe(false)
  expect(w.text()).toContain('返回招募任务队列')
  w.unmount()
})
it.each([
  undefined,
  { syncMode: 'UNKNOWN', weeklyHours: 1, hardMinimum: false },
  { syncMode: 'REQUIRED', weeklyHours: null, hardMinimum: true },
])('invalid position time blocks decisions and readiness %j', async (timeRequirement) => {
  const value = structuredClone(detail)
  value.snapshot.positions[0]!.timeRequirement = timeRequirement as never
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue(value)
  const { w } = await setup(true)
  expect(w.text()).toContain('不能按未填写处理')
  expect(w.find('#recruitment-approve-form').exists()).toBe(false)
  expect(w.find('#recruitment-reject-form').exists()).toBe(false)
  expect(w.findComponent({ name: 'ReadinessPanel' }).props('disabled')).toBe(true)
  w.unmount()
})
it('review displays frozen role time without any draft reads', async () => {
  const value = structuredClone(detail)
  value.snapshot.positions[0]!.timeRequirement = {
    syncMode: 'REQUIRED',
    weeklyHours: 2.5,
    hardMinimum: true,
  }
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue(value)
  const { w } = await setup(true)
  expect(w.text()).toContain('每周共同小时：2.5')
  expect(w.text()).toContain('仅用于后续匹配筛选')
  w.unmount()
})
it.each([[], null])(
  'empty/missing roles explain the error and block review %j',
  async (positions) => {
    const value = structuredClone(detail)
    value.snapshot.positions = positions as never
    vi.mocked(recruitmentReviewApi.detail).mockResolvedValue(value)
    const { w } = await setup(true)
    expect(w.text()).toContain('岗位时间要求未能完整读取')
    expect(w.find('#recruitment-approve-form').exists()).toBe(false)
    expect(w.find('#recruitment-reject-form').exists()).toBe(false)
    w.unmount()
  },
)

it.each([undefined, null, 1, 'HYBRID', { mode: 'EITHER' }])(
  'invalid cooperation snapshot blocks decisions and readiness %j',
  async (mode) => {
    const value = structuredClone(detail)
    value.snapshot.positions[0]!.cooperationRequirement = mode as never
    vi.mocked(recruitmentReviewApi.detail).mockResolvedValue(value)
    const { w } = await setup(true)
    expect(w.text()).toContain('岗位合作方式未能完整读取')
    expect(w.find('#recruitment-approve-form').exists()).toBe(false)
    expect(w.find('#recruitment-reject-form').exists()).toBe(false)
    expect(w.findComponent({ name: 'ReadinessPanel' }).props('disabled')).toBe(true)
    w.unmount()
  },
)
it.each([
  undefined,
  null,
  { mode: 'ANY_CITY', cities: [{ id: '4', regionName: '合成', cityName: '合成' }] },
  { mode: 'SELECTED_CITIES', cities: [] },
])('invalid location snapshot blocks decisions and readiness %j', async (rule) => {
  const value = structuredClone(detail)
  value.snapshot.positions[0]!.locationRequirement = rule as never
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue(value)
  const { w } = await setup(true)
  expect(w.text()).toContain('地点条件未能完整读取')
  expect(w.find('#recruitment-approve-form').exists()).toBe(false)
  expect(w.find('#recruitment-reject-form').exists()).toBe(false)
  expect(w.findComponent({ name: 'ReadinessPanel' }).props('disabled')).toBe(true)
  w.unmount()
})
it('review renders frozen cooperation meaning without a private draft read', async () => {
  const value = structuredClone(detail)
  value.snapshot.positions[0]!.cooperationRequirement = 'BOTH_REQUIRED'
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue(value)
  const { w } = await setup(true)
  expect(w.text()).toContain('合作方式要求：线上线下两者都必须')
  expect(w.text()).toContain('线上与线下两种合作都需要')
  w.unmount()
})

it.each([
  undefined,
  { mode: 'UNLIMITED', expectedCount: 3 },
  { mode: 'EXPECTED', expectedCount: 0 },
])('invalid experience blocks reviewer actions %j', async (rule) => {
  const value = structuredClone(detail)
  value.snapshot.positions[0]!.experienceRequirement = rule as never
  vi.mocked(recruitmentReviewApi.detail).mockResolvedValue(value)
  const { w } = await setup(true)
  expect(w.text()).toContain('经验期望未能完整读取')
  expect(w.find('#recruitment-approve-form').exists()).toBe(false)
  expect(w.find('#recruitment-reject-form').exists()).toBe(false)
  w.unmount()
})

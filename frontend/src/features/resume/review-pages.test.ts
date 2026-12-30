import { afterEach, beforeEach, it, expect, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { reviewApi } from './review-api'
import { saveEvidence } from './evidence-api'
import { submitEvidenceDecision } from './decision-api'
import { item } from './testFixtures'
import Owner from './OwnEvidenceReviewsPage.vue'
import OwnDetail from './OwnEvidenceReviewDetailPage.vue'
import Queue from './EvidenceTaskQueuePage.vue'
import TaskDetail from './EvidenceTaskDetailPage.vue'
vi.mock('./review-api', () => ({
  reviewApi: {
    ownerContext: vi.fn(),
    submit: vi.fn(),
    detail: vi.fn(),
    withdraw: vi.fn(),
    queue: vi.fn(),
    claim: vi.fn(),
    task: vi.fn(),
    download: vi.fn(),
  },
}))
vi.mock('./evidence-api', async (original) => ({
  ...(await original<typeof import('./evidence-api')>()),
  saveEvidence: vi.fn(),
}))
vi.mock('./decision-api', async (original) => ({
  ...(await original<typeof import('./decision-api')>()),
  submitEvidenceDecision: vi.fn(),
}))
const r = '22222222-2222-4222-8222-222222222222',
  f = '33333333-3333-4333-8333-333333333333',
  at = '2026-11-26T00:00:00Z'
const row = {
  id: r,
  experienceId: item.id,
  contentVersion: 2,
  awardId: null,
  status: 'PENDING' as const,
  requestVersion: 3,
  policyVersion: 'EVIDENCE_REVIEW_V1' as const,
  consentedAt: at,
  withdrawnAt: null,
}
const file = { fileId: f, mediaType: 'image/png' as const, byteSize: 3, createdAt: at }
const task = {
  id: r,
  contentVersion: 2,
  targetKind: 'EXPERIENCE' as const,
  requestVersion: 1,
  consentedAt: at,
  claimed: false,
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(reviewApi.ownerContext).mockResolvedValue({
    view: {
      experienceId: item.id,
      version: 2,
      files: [
        {
          id: f,
          experienceId: item.id,
          version: 2,
          awardId: null,
          mediaType: 'image/png',
          byteSize: 3,
          createdAt: at,
        },
      ],
    },
    awards: [],
    list: { items: [], total: 0, page: 1, size: 20 },
  })
  vi.mocked(reviewApi.submit).mockResolvedValue({
    requestId: r,
    requestVersion: 1,
    status: 'PENDING',
  })
  vi.mocked(reviewApi.detail).mockResolvedValue({ request: row, files: [file], conclusion: null })
  vi.mocked(reviewApi.withdraw).mockResolvedValue({
    requestId: r,
    requestVersion: 4,
    status: 'WITHDRAWN',
  })
  vi.mocked(reviewApi.queue).mockResolvedValue({ items: [task], page: 1, size: 20, total: 1 })
  vi.mocked(reviewApi.claim).mockResolvedValue({ requestId: r, requestVersion: 2 })
  vi.mocked(reviewApi.task).mockResolvedValue({
    task: { ...task, claimed: true },
    content: {
      title: '合成私有标题',
      categoryCode: 'TECHNOLOGY',
      roleText: '自述角色',
      resultText: '自述成果',
      startDate: null,
      endDate: null,
    },
    award: null,
    files: [file],
  })
  vi.mocked(submitEvidenceDecision).mockResolvedValue({
    requestId: r,
    requestVersion: 2,
    status: 'APPROVED',
  })
})
const wrappers: VueWrapper[] = []
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(
  Page: typeof Owner,
  path = '/test/' + item.id + '/2',
  roles = ['USER'],
  signedIn = true,
) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn)
    session.user = {
      id: '1',
      email: 'synthetic@example.test',
      nickname: '合成',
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
      { path: '/test/:id/:version/:request?', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push(path)
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!

it('guest does not read owner data', async () => {
  const { w } = await setup(Owner, undefined, undefined, false)
  expect(reviewApi.ownerContext).not.toHaveBeenCalled()
  expect(w.text()).toContain('登录后继续')
})
it('ordinary user cannot read reviewer queue', async () => {
  const { w } = await setup(Queue)
  expect(reviewApi.queue).not.toHaveBeenCalled()
  expect(w.text()).toContain('没有此页面的操作权限')
})
it('owner needs a chosen file and independent consent before submitting exact snapshot', async () => {
  const { w } = await setup(Owner)
  await button(w, '提交材料审核申请').trigger('click')
  expect(reviewApi.submit).not.toHaveBeenCalled()
  await w.get('input[value="' + f + '"]').setValue(true)
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  await button(w, '提交材料审核申请').trigger('click')
  await flushPromises()
  expect(reviewApi.submit).toHaveBeenCalledWith(
    item.id,
    2,
    { awardId: null, fileIds: [f], policyVersion: 'EVIDENCE_REVIEW_V1', consentAccepted: true },
    expect.any(String),
  )
  expect(w.text()).toContain('回执不代表审核通过')
  expect(w.get('a[href$="/' + r + '"]').text()).toContain('当前状态')
})
it('owner selection changes revoke confirmation', async () => {
  const { w } = await setup(Owner)
  await w.get('input[value="' + f + '"]').setValue(true)
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  await w.get('input[value="' + f + '"]').setValue(false)
  expect(w.findAll('input[type=checkbox]').at(-1)!.element).toHaveProperty('checked', false)
})
it('withdraw sends latest request version, not content version', async () => {
  const { w } = await setup(OwnDetail, '/test/' + item.id + '/2/' + r)
  await w.get('input[type=checkbox]').setValue(true)
  await button(w, '撤回审核授权').trigger('click')
  await flushPromises()
  expect(reviewApi.withdraw).toHaveBeenCalledWith(item.id, 2, r, 3, expect.any(String))
})
it('reviewer claims only after choosing task and confirming', async () => {
  const { w } = await setup(Queue, undefined, ['MODERATOR'])
  await w.get('input[type=radio]').setValue(true)
  await button(w, '领取审核任务').trigger('click')
  expect(reviewApi.claim).not.toHaveBeenCalled()
  await w.get('input[type=checkbox]').setValue(true)
  await button(w, '领取审核任务').trigger('click')
  await flushPromises()
  expect(reviewApi.claim).toHaveBeenCalledWith(r, 1, expect.any(String))
})
it('task permission failure on download clears private content', async () => {
  vi.mocked(reviewApi.download).mockRejectedValue(
    new ApiError(404, { code: 'REVOKED', message: '授权不可用' }),
  )
  const { w } = await setup(TaskDetail, '/test/' + item.id + '/2/' + r, ['MODERATOR'])
  await button(w, '下载授权材料 1').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain('合成私有标题')
  expect(saveEvidence).not.toHaveBeenCalled()
})
it('late download after logout never saves old private material', async () => {
  let finish!: (b: Blob) => void
  vi.mocked(reviewApi.download).mockReturnValue(new Promise((r) => (finish = r)))
  const { w, session } = await setup(TaskDetail, '/test/' + item.id + '/2/' + r, ['MODERATOR'])
  await button(w, '下载授权材料 1').trigger('click')
  session.user = null
  await flushPromises()
  finish(new Blob(['abc'], { type: 'image/png' }))
  await flushPromises()
  expect(saveEvidence).not.toHaveBeenCalled()
  expect(w.text()).not.toContain('合成私有标题')
})

it('decision has no default, needs a valid explanation and an independent confirmation', async () => {
  const { w } = await setup(TaskDetail, '/test/' + item.id + '/2/' + r, ['MODERATOR'])
  expect(w.get('select').element).toHaveProperty('value', '')
  await button(w, '确认提交审核结论').trigger('click')
  expect(submitEvidenceDecision).not.toHaveBeenCalled()
  await w.get('select').setValue('APPROVED')
  await w.get('textarea').setValue('字'.repeat(1001))
  expect(w.text()).toContain('1001 / 1000')
  expect(w.get('input[type=checkbox]').attributes('disabled')).toBeDefined()
  await w.get('textarea').setValue('材料相符')
  await button(w, '确认提交审核结论').trigger('click')
  expect(submitEvidenceDecision).not.toHaveBeenCalled()
})
it.each(['APPROVED', 'REJECTED'] as const)(
  'submits explicit %s with the task version and clears private body on receipt',
  async (decision) => {
    vi.mocked(submitEvidenceDecision).mockResolvedValue({
      requestId: r,
      requestVersion: 2,
      status: decision,
    })
    const { w } = await setup(TaskDetail, '/test/' + item.id + '/2/' + r, ['MODERATOR'])
    await w.get('select').setValue(decision)
    await w.get('textarea').setValue('  合成材料核对说明  ')
    await w.get('input[type=checkbox]').setValue(true)
    await button(w, '确认提交审核结论').trigger('click')
    await flushPromises()
    expect(submitEvidenceDecision).toHaveBeenCalledWith(
      r,
      { expectedRequestVersion: 1, decision, note: '合成材料核对说明' },
      expect.any(String),
    )
    expect(w.text()).toContain('审核结案回执')
    expect(w.text()).not.toContain('合成私有标题')
    expect(w.findAll('textarea, select').length).toBe(0)
    expect(w.findAll('button').some((b) => b.text().includes('下载授权材料'))).toBe(false)
  },
)
it('changing a decision or explanation cancels confirmation', async () => {
  const { w } = await setup(TaskDetail, '/test/' + item.id + '/2/' + r, ['MODERATOR'])
  await w.get('select').setValue('APPROVED')
  await w.get('textarea').setValue('说明')
  await w.get('input[type=checkbox]').setValue(true)
  await w.get('textarea').setValue('更新说明')
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  await w.get('input[type=checkbox]').setValue(true)
  await w.get('select').setValue('REJECTED')
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
})
it('unknown decision result freezes fields and retries original body and key', async () => {
  vi.mocked(submitEvidenceDecision).mockRejectedValueOnce(
    new ApiError(0, { code: 'LOST', message: '连接中断' }),
  )
  const { w } = await setup(TaskDetail, '/test/' + item.id + '/2/' + r, ['MODERATOR'])
  await w.get('select').setValue('APPROVED')
  await w.get('textarea').setValue('原说明')
  await w.get('input[type=checkbox]').setValue(true)
  await button(w, '确认提交审核结论').trigger('click')
  await flushPromises()
  const first = vi.mocked(submitEvidenceDecision).mock.calls[0]
  expect(w.text()).toContain('结果尚未确认')
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  await button(w, '重试原请求').trigger('click')
  await flushPromises()
  expect(vi.mocked(submitEvidenceDecision).mock.calls[1]).toEqual(first)
  expect(w.text()).toContain('审核结案回执')
})
it('state conflict needs explicit discard and reread before another decision', async () => {
  vi.mocked(submitEvidenceDecision).mockRejectedValueOnce(
    new ApiError(409, { code: 'CHANGED', message: '版本已变化' }),
  )
  const { w } = await setup(TaskDetail, '/test/' + item.id + '/2/' + r, ['MODERATOR'])
  await w.get('select').setValue('APPROVED')
  await w.get('textarea').setValue('原说明')
  await w.get('input[type=checkbox]').setValue(true)
  await button(w, '确认提交审核结论').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('请重新读取后核对')
  await button(w, '重新核对访问权限').trigger('click')
  expect(w.text()).toContain('重新读取会清除未提交的决定与说明')
  await button(w, '放弃草稿并重新读取').trigger('click')
  await flushPromises()
  expect(w.get('select').element).toHaveProperty('value', '')
  expect(w.get('textarea').element).toHaveProperty('value', '')
  expect(reviewApi.task).toHaveBeenCalledTimes(2)
})
it('decision permission loss clears both task data and draft', async () => {
  vi.mocked(submitEvidenceDecision).mockRejectedValue(
    new ApiError(404, { code: 'REVOKED', message: '授权不可用' }),
  )
  const { w } = await setup(TaskDetail, '/test/' + item.id + '/2/' + r, ['MODERATOR'])
  await w.get('select').setValue('REJECTED')
  await w.get('textarea').setValue('私人草稿说明')
  await w.get('input[type=checkbox]').setValue(true)
  await button(w, '确认提交审核结论').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('未找到可访问的资料')
  expect(w.text()).not.toContain('合成私有标题')
  expect(w.find('textarea').exists()).toBe(false)
})
it('late decision receipt after logout never appears for another identity', async () => {
  let finish!: (r: Awaited<ReturnType<typeof submitEvidenceDecision>>) => void
  vi.mocked(submitEvidenceDecision).mockReturnValue(new Promise((resolve) => (finish = resolve)))
  const { w, session } = await setup(TaskDetail, '/test/' + item.id + '/2/' + r, ['MODERATOR'])
  await w.get('select').setValue('APPROVED')
  await w.get('textarea').setValue('说明')
  await w.get('input[type=checkbox]').setValue(true)
  await button(w, '确认提交审核结论').trigger('click')
  session.user = null
  await flushPromises()
  finish({ requestId: r, requestVersion: 2, status: 'APPROVED' })
  await flushPromises()
  expect(w.text()).not.toContain('审核结案回执')
  expect(w.text()).not.toContain('合成私有标题')
})
it.each(['APPROVED', 'REJECTED'] as const)(
  'owner sees private %s conclusion as plain text with no withdrawal',
  async (status) => {
    const note = '<img src=x onerror="alert(1)"> 合成说明'
    vi.mocked(reviewApi.detail).mockResolvedValue({
      request: { ...row, status },
      files: [file],
      conclusion: { decision: status, note, sourceType: 'MATERIAL_REVIEW', reviewedAt: at },
    })
    const { w } = await setup(OwnDetail, '/test/' + item.id + '/2/' + r)
    expect(w.text()).toContain(note)
    expect(w.find('img[src=x]').exists()).toBe(false)
    expect(w.find('input[type=checkbox]').exists()).toBe(false)
    expect(w.text()).toContain('不代表主办方确认')
    expect(w.text()).toContain(
      status === 'REJECTED' ? '重新选择材料并申请' : '同版同目标不能重复申请',
    )
  },
)

import { beforeEach, it, expect, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { recruitmentApi } from './api'
import { matchingProfileApi } from '../../user/matching-profile/api'
import { moderationApi } from '../../competition/moderation/api'
import { draft, source, options } from './testFixtures'
import Page from './RecruitmentEditorPage.vue'
vi.mock('./api', () => ({ recruitmentApi: { read: vi.fn(), save: vi.fn() } }))
vi.mock('../../user/matching-profile/api', () => ({ matchingProfileApi: { options: vi.fn() } }))
vi.mock('../../competition/moderation/api', () => ({ moderationApi: { publicDetail: vi.fn() } }))
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(recruitmentApi.read).mockResolvedValue(structuredClone(draft))
  vi.mocked(recruitmentApi.save).mockResolvedValue({ id: '11', version: 2, lifecycle: 'ACTIVE' })
  vi.mocked(matchingProfileApi.options).mockResolvedValue(structuredClone(options))
  vi.mocked(moderationApi.publicDetail).mockResolvedValue(structuredClone(source))
})
async function setup(signedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn)
    session.user = {
      id: '1',
      email: 'ui@example.test',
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
      { path: '/test/:id', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页面</p>' } },
    ],
  })
  await router.push('/test/11')
  await router.isReady()
  const wrapper = mount(Page, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { wrapper, session, router }
}
it('does not fetch private data for a guest', async () => {
  const { wrapper: w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(recruitmentApi.read).not.toHaveBeenCalled()
  w.unmount()
})
it('hydrates stable positions but never preconfirms or renders source HTML', async () => {
  const { wrapper: w } = await setup()
  expect(w.get('#DEV-title').element).toHaveProperty('value', '开发')
  expect(w.find('img').exists()).toBe(false)
  const boxes = w.findAll('input[type=checkbox]')
  expect(boxes.at(-1)!.element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(recruitmentApi.save).not.toHaveBeenCalled()
  w.unmount()
})
it('saves an explicit confirmed snapshot and requires confirmation again', async () => {
  const { wrapper: w } = await setup()
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(recruitmentApi.save).toHaveBeenCalledWith(
    '11',
    expect.objectContaining({ expectedVersion: 1, captainPositionCode: 'DEV' }),
    expect.any(String),
  )
  expect(w.findAll('input[type=checkbox]').at(-1)!.element).toHaveProperty('checked', false)
  expect(w.text()).toContain('私有招募草稿已保存')
  w.unmount()
})
it('empty new drafts allow adding positions without inventing captain assignment', async () => {
  vi.mocked(recruitmentApi.read).mockResolvedValue({
    ...draft,
    captainPositionCode: null,
    positions: [],
  })
  const { wrapper: w } = await setup()
  await w
    .findAll('button')
    .find((b) => b.text() === '添加岗位')!
    .trigger('click')
  expect(w.findAll('.position-editor')).toHaveLength(1)
  expect(w.get('input[type=radio]').element).toHaveProperty('checked', false)
  w.unmount()
})
it('unknown write outcome retries the same key and retains input', async () => {
  vi.mocked(recruitmentApi.save).mockRejectedValueOnce(new Error('网络未知'))
  const { wrapper: w } = await setup()
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  const key = vi.mocked(recruitmentApi.save).mock.calls[0]![2]
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(recruitmentApi.save).mock.calls[1]![2]).toBe(key)
  w.unmount()
})
it('conflict preserves edits and reread requires discard confirmation', async () => {
  vi.mocked(recruitmentApi.save).mockRejectedValue(
    new ApiError(409, { code: 'TEAM_DRAFT_CONFLICT', message: '版本已变化' }),
  )
  const { wrapper: w } = await setup()
  await w.get('#recruit-goal').setValue('未保存的修改')
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  await w.get('form').trigger('submit')
  expect(recruitmentApi.save).toHaveBeenCalledTimes(1)
  await w
    .findAll('button')
    .find((b) => b.text() === '重新读取草稿')!
    .trigger('click')
  expect(w.text()).toContain('替换尚未保存')
  expect(recruitmentApi.read).toHaveBeenCalledTimes(1)
  await w
    .findAll('button')
    .find((b) => b.text() === '确认丢弃并重新读取')!
    .trigger('click')
  await flushPromises()
  expect(w.findAll('input[type=checkbox]').at(-1)!.element).toHaveProperty('checked', false)
  expect(w.text()).not.toContain('版本已变化')
  w.unmount()
})
it('saved then failed reread never submits again', async () => {
  const { wrapper: w } = await setup()
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  vi.mocked(recruitmentApi.read).mockRejectedValueOnce(new Error('读取失败'))
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.text()).toContain('草稿已保存，但最新记录未读取')
  expect(w.find('form').exists()).toBe(false)
  expect(recruitmentApi.save).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('private content remains viewable but source failure prevents editing', async () => {
  vi.mocked(moderationApi.publicDetail).mockRejectedValue(
    new ApiError(404, { code: 'COMPETITION_ARCHIVED', message: '已归档' }),
  )
  const { wrapper: w } = await setup()
  expect(w.get('#recruit-name').element).toHaveProperty('value', draft.team.name)
  expect(w.get('fieldset').attributes()).toHaveProperty('disabled')
  await w.get('form').trigger('submit')
  expect(recruitmentApi.save).not.toHaveBeenCalled()
  w.unmount()
})
it('other user 404 has no private form', async () => {
  vi.mocked(recruitmentApi.read).mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '未找到' }),
  )
  const { wrapper: w } = await setup()
  expect(w.text()).toContain('未找到可访问的资料')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('late saved results cannot appear after switching identity', async () => {
  let resolve!: (v: { id: string; version: number; lifecycle: string }) => void
  vi.mocked(recruitmentApi.save).mockReturnValue(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { wrapper: w, session } = await setup()
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  await w.get('form').trigger('submit')
  session.user = { ...session.user!, id: '2' }
  await flushPromises()
  resolve({ id: '11', version: 2, lifecycle: 'ACTIVE' })
  await flushPromises()
  expect(w.text()).not.toContain('私有招募草稿已保存')
  w.unmount()
})

it('enables multiple-member editing, retains the captain position and shows server occupancy limits', async () => {
  const multiple = structuredClone(draft)
  multiple.team.memberCount = 2
  multiple.positions[0]!.targetCount = 2
  multiple.positions.push({
    id: '42',
    code: 'DESIGN',
    title: '设计',
    targetCount: 1,
    memberCount: 1,
    requirementsText: null,
    skills: [],
  })
  vi.mocked(recruitmentApi.read).mockResolvedValue(multiple)
  const { wrapper: w } = await setup()
  expect(w.get('form > fieldset').attributes('disabled')).toBeUndefined()
  expect(w.text()).toContain('各岗位占用由服务器在保存时重新核对')
  expect(w.get('#recruit-capacity').attributes('min')).toBe('2')
  expect(w.get('a[href="/account/teams/11/members"]').text()).toBe('查看当前队内成员')
  expect(w.get('input[type=radio][value=DESIGN]').attributes()).toHaveProperty('disabled')
  expect(
    w
      .get('.position-editor')
      .findAll('button')
      .find((b) => b.text() === '从工作稿停用')!
      .attributes(),
  ).toHaveProperty('disabled')
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(recruitmentApi.save).toHaveBeenCalledWith(
    '11',
    expect.objectContaining({ captainPositionCode: 'DEV' }),
    expect.any(String),
  )
  w.unmount()
})
it('retains multiple-member inputs on occupied-position conflict and requires reread plus fresh consent', async () => {
  const multiple = structuredClone(draft)
  multiple.team.memberCount = 2
  vi.mocked(recruitmentApi.read).mockResolvedValue(multiple)
  vi.mocked(recruitmentApi.save).mockRejectedValueOnce(
    new ApiError(409, { code: 'TEAM_DRAFT_CONFLICT', message: '岗位目标不能低于有效成员占用' }),
  )
  const { wrapper: w } = await setup()
  await w.get('#recruit-goal').setValue('多人未保存目标')
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.get('#recruit-goal').element).toHaveProperty('value', '多人未保存目标')
  expect(w.text()).toContain('核对成员人数与各岗位目标')
  await w.get('form').trigger('submit')
  expect(recruitmentApi.save).toHaveBeenCalledTimes(1)
  await w
    .findAll('button')
    .find((b) => b.text() === '重新读取草稿')!
    .trigger('click')
  expect(w.text()).toContain('替换尚未保存')
  vi.mocked(recruitmentApi.read).mockResolvedValue({
    ...multiple,
    team: { ...multiple.team, version: 8, memberCount: 3 },
  })
  await w
    .findAll('button')
    .find((b) => b.text() === '确认丢弃并重新读取')!
    .trigger('click')
  await flushPromises()
  await w.get('form').trigger('submit')
  expect(recruitmentApi.save).toHaveBeenCalledTimes(1)
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(recruitmentApi.save).mock.calls[1]![1].expectedVersion).toBe(8)
  w.unmount()
})
it.each([401, 403, 404])(
  'clears private multiple-member inputs after write access is lost (%s)',
  async (status) => {
    vi.mocked(recruitmentApi.read).mockResolvedValue({
      ...draft,
      team: { ...draft.team, memberCount: 2 },
    })
    vi.mocked(recruitmentApi.save).mockRejectedValueOnce(
      new ApiError(status, { code: 'NOT_FOUND', message: '访问已失效' }),
    )
    const { wrapper: w } = await setup()
    await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(w.find('form').exists()).toBe(false)
    expect(w.text()).not.toContain(draft.team.name)
    w.unmount()
  },
)

it('blocks a known occupied target deficit before a request and preserves entered text', async () => {
  const d = structuredClone(draft)
  d.team.memberCount = d.positions[0]!.memberCount = 3
  d.positions[0]!.targetCount = 2
  vi.mocked(recruitmentApi.read).mockResolvedValue(d)
  const { wrapper: w } = await setup()
  await w.get('#recruit-goal').setValue('占用保护下的未保存输入')
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(recruitmentApi.save).not.toHaveBeenCalled()
  expect(w.get('#recruit-goal').element).toHaveProperty('value', '占用保护下的未保存输入')
  expect(w.text()).toContain('读取时已占的 3 人')
  await w.get('#DEV-target').setValue(3)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(recruitmentApi.save).toHaveBeenCalledTimes(1)
  w.unmount()
})
it.each([undefined, -1])(
  'keeps unknown or malformed count %s visible without allowing a save',
  async (value) => {
    const d = structuredClone(draft)
    d.positions[0]!.memberCount = value as number
    vi.mocked(recruitmentApi.read).mockResolvedValue(d)
    const { wrapper: w } = await setup()
    expect(w.text()).toContain('岗位占用信息未能读取')
    expect(w.text()).not.toContain('读取时已占 0 人')
    await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
    expect(w.get('button[type=submit]').attributes()).toHaveProperty('disabled')
    await w.get('form').trigger('submit')
    expect(recruitmentApi.save).not.toHaveBeenCalled()
    w.unmount()
  },
)
it('refreshes displayed counts and lower bounds with the newly read draft version', async () => {
  const { wrapper: w } = await setup()
  expect(w.get('.position-occupancy').text()).toBe('读取时已占 1 人')
  const d = structuredClone(draft)
  d.team.version = 8
  d.team.memberCount = d.positions[0]!.memberCount = 2
  vi.mocked(recruitmentApi.read).mockResolvedValue(d)
  await w
    .findAll('button')
    .find((b) => b.text() === '重新读取草稿')!
    .trigger('click')
  await flushPromises()
  expect(w.get('.position-occupancy').text()).toBe('读取时已占 2 人')
  expect(w.get('#DEV-target').attributes('min')).toBe('2')
  expect(w.text()).toContain('团队版本 8')
  w.unmount()
})

function withOmitted(memberCount = 0) {
  const d = structuredClone(draft)
  d.omittedPositions = [
    {
      ...d.positions[0]!,
      id: '42',
      code: 'OLD',
      title: '私有可恢复岗位',
      targetCount: 1,
      memberCount,
    },
  ]
  return d
}
it('restores a private omitted role and serializes only its original code and editable content', async () => {
  vi.mocked(recruitmentApi.read).mockResolvedValue(withOmitted())
  const { wrapper: w } = await setup()
  await w.get('button[aria-label="恢复岗位 私有可恢复岗位"]').trigger('click')
  await w.get('#DEV-target').setValue(2)
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  const body = vi.mocked(recruitmentApi.save).mock.calls[0]![1]
  expect(body.positions.map((p) => p.code)).toEqual(['DEV', 'OLD'])
  expect(body.positions[1]).not.toHaveProperty('memberCount')
  expect(body.positions[1]).not.toHaveProperty('id')
  expect(body).not.toHaveProperty('omittedPositions')
  expect(body).not.toHaveProperty('omittedPositionCodes')
  w.unmount()
})
it('retains local omissions on unknown save results and retries the same key and intent', async () => {
  const d = withOmitted()
  d.positions.push(d.omittedPositions![0]!)
  d.omittedPositions = []
  d.positions[0]!.targetCount = 2
  vi.mocked(recruitmentApi.read).mockResolvedValue(d)
  vi.mocked(recruitmentApi.save).mockRejectedValue(new Error('未知网络结果'))
  const { wrapper: w } = await setup()
  await w
    .findAll('.position-editor')[1]!
    .findAll('button')
    .find((b) => b.text() === '从工作稿停用')!
    .trigger('click')
  await w.get('#DEV-target').setValue(3)
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  await w.get('form').trigger('submit')
  await flushPromises()
  const calls = vi.mocked(recruitmentApi.save).mock.calls
  expect(calls).toHaveLength(2)
  expect(calls[1]).toEqual(calls[0])
  expect(calls[0]![1].omittedPositionCodes).toEqual(['OLD'])
  expect(w.text()).toContain('私有可恢复岗位')
  w.unmount()
})
it('requires restoring an occupied omitted role before saving and never adjusts targets for the user', async () => {
  vi.mocked(recruitmentApi.read).mockResolvedValue(withOmitted(1))
  const { wrapper: w } = await setup()
  expect(w.text()).toContain('此岗位已有有效成员，请先恢复原岗')
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
  await w.get('form').trigger('submit')
  expect(recruitmentApi.save).not.toHaveBeenCalled()
  await w.get('button[aria-label="恢复岗位 私有可恢复岗位"]').trigger('click')
  expect(w.get('#DEV-target').element).toHaveProperty('value', '3')
  await w.get('#DEV-target').setValue(2)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(recruitmentApi.save).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('treats local restoration as an unsaved change when refreshing', async () => {
  vi.mocked(recruitmentApi.read).mockResolvedValue(withOmitted())
  const { wrapper: w } = await setup()
  await w.get('button[aria-label="恢复岗位 私有可恢复岗位"]').trigger('click')
  await w
    .findAll('button')
    .find((b) => b.text() === '重新读取草稿')!
    .trigger('click')
  expect(w.text()).toContain('替换尚未保存')
  expect(recruitmentApi.read).toHaveBeenCalledTimes(1)
  await w
    .findAll('button')
    .find((b) => b.text() === '确认丢弃并重新读取')!
    .trigger('click')
  await flushPromises()
  expect(w.find('#OLD-title').exists()).toBe(false)
  expect(w.find('button[aria-label="恢复岗位 私有可恢复岗位"]').exists()).toBe(true)
  w.unmount()
})
it.each([401, 403, 404])(
  'clears private omitted positions and restore controls on lost write access (%s)',
  async (status) => {
    vi.mocked(recruitmentApi.read).mockResolvedValue(withOmitted())
    vi.mocked(recruitmentApi.save).mockRejectedValue(
      new ApiError(status, { code: 'NOT_FOUND', message: '权限失效' }),
    )
    const { wrapper: w } = await setup()
    await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(w.text()).not.toContain('私有可恢复岗位')
    expect(w.find('.omitted-positions').exists()).toBe(false)
    w.unmount()
  },
)

import { afterEach, beforeEach, it, expect, vi } from 'vitest'
import { createPinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { http, ApiError } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import type { UserProfile } from '../../auth/types'
import { moderationApi } from '../../competition/moderation/api'
import { submissionApi } from '../submissions/api'
import { source, draft } from '../recruitment/testFixtures'
import { snapshot } from '../submissions/testFixtures'
import { esportsEnabled } from '../../release/features'
import { emptyForm } from '../recruitment/form'
import { usePublishScratch } from './scratch'
import { type DraftPreview, previewDraft } from './api'
import Page from './PublicationPage.vue'

function preview(categoryCode = 'TECHNOLOGY'): DraftPreview {
  return {
    team: { ...draft.team, categoryCode },
    cooperationMode: 'ONLINE',
    cityText: null,
    captainPositionCode: 'DEV',
    omittedPositionCodes: [],
    positions: structuredClone(snapshot.positions),
    matching: snapshot.matching,
    schedule: snapshot.schedule,
    sportVenueRequirement: snapshot.sportVenueRequirement,
    sportRequirement: snapshot.sportRequirement,
    gameRequirement: snapshot.gameRequirement,
  }
}
const person = { id: '1', roles: ['USER'] } as UserProfile
const wire = (value: unknown) => ({ data: { data: value } }) as Awaited<ReturnType<typeof http.get>>
const clicked = async (w: VueWrapper, label: string) => {
  await w
    .findAll('button')
    .find((b) => b.text() === label)!
    .trigger('click')
  await flushPromises()
}
beforeEach(() => {
  vi.spyOn(http, 'get').mockResolvedValue(wire(preview()))
  vi.spyOn(moderationApi, 'publicDetail').mockResolvedValue(source)
  vi.spyOn(submissionApi, 'submit').mockResolvedValue({
    id: '40',
    teamId: '11',
    teamVersion: 2,
    state: 'PENDING',
  })
})
afterEach(() => {
  vi.restoreAllMocks()
  esportsEnabled.value = false
})
async function setup(user: UserProfile | null = person) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/account/teams/:id/publish', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>外部页面</p>' } },
    ],
  })
  await router.push('/account/teams/11/publish?step=6')
  const pinia = createPinia()
  const session = useSessionStore(pinia)
  session.user = user
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { w, session, pinia }
}
async function confirmStep(w: VueWrapper) {
  await clicked(w, '下一步 · 预览招募')
  expect(w.text()).toContain('历史技能名')
  expect(w.text()).not.toContain('提交于')
  await clicked(w, '核对完成，前往确认')
  expect(w.find('img').exists()).toBe(false)
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
}
it('previews exactly the saved work, requires explicit confirmation and prevents repeated submission', async () => {
  const { w } = await setup()
  expect(http.get).toHaveBeenCalledWith('/me/teams/11/recruitment-draft/preview')
  expect(w.get('[aria-current=step]').text()).toContain('匹配要求')
  expect(w.find('a[href$="position-location?from=publish"]').exists()).toBe(true)
  expect(w.text()).not.toContain('运动水平')
  await confirmStep(w)
  await w.get('form').trigger('submit')
  expect(submissionApi.submit).not.toHaveBeenCalled()
  await w.get('input[type=checkbox]').setValue(true)
  await Promise.all([w.get('form').trigger('submit'), w.get('form').trigger('submit')])
  await flushPromises()
  expect(submissionApi.submit).toHaveBeenCalledTimes(1)
  expect(submissionApi.submit).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 1, eligibilityAcknowledged: true },
    expect.any(String),
  )
  expect(w.text()).toContain('仍未公开')
  expect(w.get('a[href$="/submissions/40"]').attributes('href')).toBe(
    '/account/teams/11/submissions/40',
  )
  w.unmount()
})
it('retains the operation key across an uncertain result and locks a stale version until re-read', async () => {
  vi.mocked(submissionApi.submit)
    .mockRejectedValueOnce(new Error('中断'))
    .mockRejectedValueOnce(new ApiError(409, { code: 'STALE', message: '版本已更新' }))
  const { w } = await setup()
  await confirmStep(w)
  await w.get('input[type=checkbox]').setValue(true)
  for (let i = 0; i < 3; i++) {
    await w.get('form').trigger('submit')
    await flushPromises()
  }
  const calls = vi.mocked(submissionApi.submit).mock.calls
  expect(calls).toHaveLength(2)
  expect(calls[1]![2]).toBe(calls[0]![2])
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  await clicked(w, '重新读取工作稿')
  expect(w.get('[aria-current=step]').text()).toContain('匹配要求')
  w.unmount()
})
it.each([
  ['SPORTS', '运动水平', '区服'],
  ['ESPORTS', '区服', '运动水平'],
])('uses only domain editors for %s', async (category, show, hide) => {
  esportsEnabled.value = true
  vi.mocked(http.get).mockResolvedValue(wire(preview(category)))
  vi.mocked(moderationApi.publicDetail).mockResolvedValue({
    ...source,
    content: { ...source.content, categoryCode: category },
  })
  const { w } = await setup()
  expect(w.text()).toContain(show)
  expect(w.text()).not.toContain(hide)
  expect(w.text()).not.toContain('同领域经验')
  w.unmount()
})
it('does not read for a guest or allow a changed source or a frozen team to continue', async () => {
  const guest = await setup(null)
  expect(http.get).not.toHaveBeenCalled()
  guest.w.unmount()
  vi.mocked(moderationApi.publicDetail).mockResolvedValueOnce({ ...source, revisionId: '90' })
  const { w } = await setup()
  expect(w.text()).toContain('核对赛事来源')
  expect(w.find('.guide-checklist').exists()).toBe(false)
  const frozen = preview()
  frozen.team.reviewStatus = 'PENDING'
  vi.mocked(http.get).mockResolvedValue(wire(frozen))
  await clicked(w, '重新读取工作稿')
  expect(w.text()).toContain('没有可编辑')
  expect(submissionApi.submit).not.toHaveBeenCalled()
  w.unmount()
})
it('never mixes team identifiers or uses malformed draft data', async () => {
  await expect(previewDraft('20')).rejects.toThrow('同一版本')
  vi.mocked(http.get).mockResolvedValue(wire({ ...preview(), positions: null }))
  await expect(previewDraft('11')).rejects.toThrow('同一版本')
})
it('isolates incomplete input by version and sign-in, and blocks publication before resolving pending edits', async () => {
  const { w, session, pinia } = await setup()
  const scratch = usePublishScratch(pinia)
  const input = { ...emptyForm(), goal: '未确认输入' }
  scratch.keep('positions', '11', '1', input)
  await clicked(w, '重新读取工作稿')
  expect(w.text()).toContain('未保存的岗位修改')
  expect(w.text()).not.toContain(input.goal)
  expect(scratch.restore('positions', '11', '1')).toEqual(input)
  expect(scratch.restore('positions', '11', '2')).toBeUndefined()
  expect(scratch.restore('positions', '11', '1')).toBeUndefined()
  scratch.keep('positions', '11', '1', input)
  session.authGeneration++
  expect(scratch.restore('positions', '11', '1')).toBeUndefined()
  scratch.keep('positions', '11', '1', input)
  session.user = { ...person, id: '2' }
  expect(scratch.restore('positions', '11', '1')).toBeUndefined()
  w.unmount()
})

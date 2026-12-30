import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { publicResumeApi, type PublishContext } from './public-resume-api'
import Profile from './ResumePublicProfilePage.vue'
import Entry from './ExperiencePublishPage.vue'
import Visitor from './PublicResumePage.vue'
import Source from './ResumeSourcePage.vue'
import Verification from './ResumeVerificationPage.vue'
import AwardVerification from './AwardVerificationPage.vue'
import { awardVerificationApi } from './award-verification-api'
vi.mock('./award-verification-api', async (original) => ({
  ...(await original<typeof import('./award-verification-api')>()),
  awardVerificationApi: { read: vi.fn(), context: vi.fn(), save: vi.fn() },
}))
import { verificationApi } from './verification-api'
vi.mock('./verification-api', async (original) => ({
  ...(await original<typeof import('./verification-api')>()),
  verificationApi: { read: vi.fn(), save: vi.fn() },
}))
import { sourceApi } from './source-api'
import { publicationApi } from './publication-api'
vi.mock('./source-api', async (original) => ({
  ...(await original<typeof import('./source-api')>()),
  sourceApi: { read: vi.fn(), save: vi.fn() },
}))
vi.mock('./publication-api', async (original) => ({
  ...(await original<typeof import('./publication-api')>()),
  publicationApi: { context: vi.fn() },
}))
vi.mock('./public-resume-api', async (original) => ({
  ...(await original<typeof import('./public-resume-api')>()),
  publicResumeApi: {
    profile: vi.fn(),
    context: vi.fn(),
    page: vi.fn(),
    saveProfile: vi.fn(),
    writeEntry: vi.fn(),
  },
}))
const id = '11111111-1111-4111-8111-111111111111'
const profile = () => ({
  publicId: null,
  publicName: '',
  version: 0,
  generation: 0,
  enabled: false,
  state: 'DISABLED' as const,
  available: false,
})
const context = (): PublishContext => ({
  profile: {
    ...profile(),
    publicId: id,
    publicName: '公开名',
    version: 1,
    generation: 1,
    enabled: true,
    available: true,
    state: 'ENABLED',
  },
  preview: {
    title: '合成私有经历',
    currentVersion: 2,
    settings: {
      version: 3,
      contentVersion: 2,
      fields: ['ROLE'],
      enabled: true,
      state: 'PREPARED',
      publicAvailable: false,
    },
    content: null,
  },
  entry: {
    version: 0,
    contentVersion: null,
    settingsVersion: null,
    enabled: false,
    state: 'NOT_PUBLISHED',
    publicAvailable: false,
  },
})
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(awardVerificationApi.context).mockResolvedValue({
    awards: {
      experienceId: id,
      version: 2,
      awards: [
        {
          awardId: id,
          name: '合成奖项A',
          levelText: '',
          awardedOn: null,
          sourceType: 'USER_CLAIM',
          createdAt: '2026-11-28T00:00:00Z',
        },
      ],
    },
    settings: { version: 0, contentVersion: null, state: 'DISABLED', selections: [] },
  })
  vi.mocked(awardVerificationApi.save).mockResolvedValue({
    version: 1,
    contentVersion: 2,
    selectedCount: 1,
  })
  vi.mocked(verificationApi.read).mockResolvedValue({
    version: 0,
    contentVersion: null,
    enabled: false,
    state: 'DISABLED',
    verification: null,
  })
  vi.mocked(verificationApi.save).mockResolvedValue({
    version: 1,
    contentVersion: 2,
    enabled: true,
  })
  vi.mocked(sourceApi.read).mockResolvedValue({
    version: 0,
    contentVersion: null,
    enabled: false,
    state: 'DISABLED',
    source: null,
  })
  vi.mocked(publicationApi.context).mockResolvedValue(context().preview)
  vi.mocked(sourceApi.save).mockResolvedValue({ version: 1, contentVersion: 2, enabled: true })
  vi.mocked(publicResumeApi.profile).mockResolvedValue(profile())
  vi.mocked(publicResumeApi.context).mockResolvedValue(context())
  vi.mocked(publicResumeApi.saveProfile).mockResolvedValue({
    publicId: id,
    version: 1,
    generation: 1,
    enabled: true,
  })
  vi.mocked(publicResumeApi.writeEntry).mockResolvedValue({
    version: 1,
    contentVersion: 2,
    settingsVersion: 3,
    enabled: true,
  })
  vi.mocked(publicResumeApi.page).mockResolvedValue({
    publicId: id,
    publicName: '合成公开名',
    page: 1,
    size: 20,
    total: 0,
    items: [],
  })
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(
  kind: 'profile' | 'entry' | 'visitor' | 'source' | 'verification' | 'award-verification',
  login = true,
) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (login)
    session.user = {
      id: '1',
      email: 'private@example.test',
      nickname: '私有昵称不可复制',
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
      { path: '/profile', component: Profile },
      { path: '/entry/:id', component: Entry },
      { path: '/source/:id', component: Source },
      { path: '/verification/:id', component: Verification },
      { path: '/award-verification/:id', component: AwardVerification },
      { path: '/visitor/:publicId', component: Visitor },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push(kind === 'profile' ? '/profile' : `/${kind}/${id}`)
  const component =
    kind === 'profile'
      ? Profile
      : kind === 'entry'
        ? Entry
        : kind === 'source'
          ? Source
          : kind === 'verification'
            ? Verification
            : kind === 'award-verification'
              ? AwardVerification
              : Visitor
  const w = mount(component, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, router, session }
}
const button = (w: VueWrapper, label: string) =>
  w.findAll('button').find((b) => b.text() === label)!
async function confirm(w: VueWrapper) {
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
it('private identity starts blank and does not copy nickname or enable anything', async () => {
  const { w } = await setup('profile')
  expect(w.get('input:not([type=checkbox])').element).toHaveProperty('value', '')
  expect(w.text()).not.toContain('私有昵称不可复制')
  await submit(w)
  expect(publicResumeApi.saveProfile).not.toHaveBeenCalled()
})
it('requires public name and separate explicit confirmation, clears old context after receipt', async () => {
  const { w } = await setup('profile')
  await w.get('input:not([type=checkbox])').setValue('新公开名')
  await w.findAll('input[type=checkbox]')[0]!.setValue(true)
  await confirm(w)
  await submit(w)
  expect(publicResumeApi.saveProfile).toHaveBeenCalledWith(
    {
      expectedVersion: 0,
      publicName: '新公开名',
      enabled: true,
      policyVersion: 'PUBLIC_RESUME_V1',
      consentAccepted: true,
    },
    expect.any(String),
  )
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('保存回执已确认')
  expect(w.find('a[href^="/resumes/"]').exists()).toBe(false)
})
it('editing public identity clears confirmation and reread asks before discarding', async () => {
  const { w } = await setup('profile')
  await confirm(w)
  await w.get('input:not([type=checkbox])').setValue('新名')
  await submit(w)
  expect(publicResumeApi.saveProfile).not.toHaveBeenCalled()
  await button(w, '重新读取公开页设置').trigger('click')
  expect(publicResumeApi.profile).toHaveBeenCalledTimes(1)
  await button(w, '保留本页选择').trigger('click')
  expect(w.get('input:not([type=checkbox])').element).toHaveProperty('value', '新名')
})
it('publishes only explicit prepared versions', async () => {
  const { w } = await setup('entry')
  await confirm(w)
  await submit(w)
  expect(publicResumeApi.writeEntry).toHaveBeenCalledWith(
    id,
    {
      expectedVersion: 0,
      expectedProfileVersion: 1,
      expectedContentVersion: 2,
      expectedSettingsVersion: 3,
      expectedSourceSettingsVersion: 0,
      expectedVerificationSettingsVersion: 0,
      expectedAwardVerificationSettingsVersion: 0,
      policyVersion: 'PUBLIC_RESUME_V1',
      consentAccepted: true,
    },
    expect.any(String),
    true,
  )
})
it('source preparation requires independent confirmation and never calls publish', async () => {
  const { w } = await setup('source')
  await w.findAll('input[type=checkbox]')[0]!.setValue(true)
  await submit(w)
  expect(sourceApi.save).not.toHaveBeenCalled()
  await confirm(w)
  await submit(w)
  expect(sourceApi.save).toHaveBeenCalledWith(
    id,
    {
      expectedVersion: 0,
      expectedContentVersion: 2,
      enabled: true,
      policyVersion: 'RESUME_SOURCE_V1',
      consentAccepted: true,
    },
    expect.any(String),
  )
  expect(publicResumeApi.writeEntry).not.toHaveBeenCalled()
  expect(w.text()).toContain('准备不等于发布')
})
it('verification preparation requires separate confirmation and does not publish', async () => {
  const { w } = await setup('verification')
  await w.findAll('input[type=checkbox]')[0]!.setValue(true)
  await submit(w)
  expect(verificationApi.save).not.toHaveBeenCalled()
  await confirm(w)
  await submit(w)
  expect(verificationApi.save).toHaveBeenCalledWith(
    id,
    {
      expectedVersion: 0,
      expectedContentVersion: 2,
      enabled: true,
      policyVersion: 'RESUME_VERIFICATION_V1',
      consentAccepted: true,
    },
    expect.any(String),
  )
  expect(publicResumeApi.writeEntry).not.toHaveBeenCalled()
  expect(w.text()).toContain('准备不等于发布')
})
it('award selection is explicit and preparation never publishes', async () => {
  const { w } = await setup('award-verification')
  await w.findAll('input[type=checkbox]')[0]!.setValue(true)
  await submit(w)
  expect(awardVerificationApi.save).not.toHaveBeenCalled()
  await confirm(w)
  await submit(w)
  expect(awardVerificationApi.save).toHaveBeenCalledWith(
    id,
    {
      expectedVersion: 0,
      expectedContentVersion: 2,
      awardIds: [id],
      policyVersion: 'AWARD_VERIFICATION_V1',
      consentAccepted: true,
    },
    expect.any(String),
  )
  expect(publicResumeApi.writeEntry).not.toHaveBeenCalled()
})
it('clearing obsolete selections is explicit even when the current award list is empty', async () => {
  vi.mocked(awardVerificationApi.context).mockResolvedValue({
    awards: { experienceId: id, version: 2, awards: [] },
    settings: {
      version: 1,
      contentVersion: 1,
      state: 'STALE',
      selections: [{ awardId: id, available: false }],
    },
  })
  const { w } = await setup('award-verification')
  expect(w.text()).toContain('旧选择')
  await button(w, '清空选择').trigger('click')
  await confirm(w)
  await submit(w)
  expect(awardVerificationApi.save).toHaveBeenCalledWith(
    id,
    {
      expectedVersion: 1,
      expectedContentVersion: 2,
      awardIds: [],
      policyVersion: 'AWARD_VERIFICATION_V1',
      consentAccepted: false,
    },
    expect.any(String),
  )
})
it('invalid selected award approval blocks publication while awards are public', async () => {
  const c = context()
  c.preview.settings.fields = ['AWARDS']
  c.awardVerification = {
    version: 1,
    contentVersion: 2,
    state: 'REVIEW_UNAVAILABLE',
    selections: [{ awardId: id, available: false }],
  }
  vi.mocked(publicResumeApi.context).mockResolvedValue(c)
  const { w } = await setup('entry')
  await confirm(w)
  await submit(w)
  expect(publicResumeApi.writeEntry).not.toHaveBeenCalled()
})
it('nonpublic awards do not block self-claim publication but still bind the selection version', async () => {
  const c = context()
  c.awardVerification = {
    version: 4,
    contentVersion: 2,
    state: 'REVIEW_UNAVAILABLE',
    selections: [{ awardId: id, available: false }],
  }
  vi.mocked(publicResumeApi.context).mockResolvedValue(c)
  const { w } = await setup('entry')
  await confirm(w)
  await submit(w)
  expect(publicResumeApi.writeEntry).toHaveBeenCalledWith(
    id,
    expect.objectContaining({ expectedAwardVerificationSettingsVersion: 4 }),
    expect.any(String),
    true,
  )
})
it('denied award selection read exposes no save form', async () => {
  vi.mocked(awardVerificationApi.context).mockRejectedValue(
    new ApiError(404, { code: 'TEST', message: '未找到可访问的资料' }),
  )
  const { w } = await setup('award-verification')
  expect(w.find('form').exists()).toBe(false)
})
it('invalid verification blocks publication without authorizing an old conclusion', async () => {
  const c = context()
  c.verification = {
    version: 1,
    contentVersion: 2,
    enabled: true,
    state: 'REVIEW_UNAVAILABLE',
    verification: null,
  }
  vi.mocked(publicResumeApi.context).mockResolvedValue(c)
  const { w } = await setup('entry')
  await confirm(w)
  await submit(w)
  expect(publicResumeApi.writeEntry).not.toHaveBeenCalled()
  expect(w.text()).toContain('核验准备已失效')
})
it('verification read denial clears private context and offers no save', async () => {
  vi.mocked(verificationApi.read).mockRejectedValue(
    new ApiError(404, { code: 'TEST', message: '未找到可访问的资料' }),
  )
  const { w } = await setup('verification')
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('合成私有经历')
})
it('unavailable source blocks publish but preserves withdrawal', async () => {
  const c = context()
  c.source = {
    version: 2,
    contentVersion: 2,
    enabled: true,
    state: 'SOURCE_UNAVAILABLE',
    source: null,
  }
  vi.mocked(publicResumeApi.context).mockResolvedValue(c)
  const { w } = await setup('entry')
  await confirm(w)
  await submit(w)
  expect(publicResumeApi.writeEntry).not.toHaveBeenCalled()
  expect(w.text()).toContain('来源准备已失效')
})
it('withdraws an outdated entry without authorizing newer content', async () => {
  const c = context()
  c.entry = {
    version: 1,
    contentVersion: 1,
    settingsVersion: 1,
    enabled: true,
    state: 'CONTENT_CHANGED',
    publicAvailable: false,
  }
  c.preview.settings.state = 'STALE'
  vi.mocked(publicResumeApi.context).mockResolvedValue(c)
  const { w } = await setup('entry')
  await confirm(w)
  await submit(w)
  expect(publicResumeApi.writeEntry).toHaveBeenCalledWith(
    id,
    { expectedVersion: 1 },
    expect.any(String),
    false,
  )
})
it('preparation or page gate blocks publication even if a submit event is forged', async () => {
  const c = context()
  c.profile.available = false
  vi.mocked(publicResumeApi.context).mockResolvedValue(c)
  const { w } = await setup('entry')
  await confirm(w)
  await submit(w)
  expect(publicResumeApi.writeEntry).not.toHaveBeenCalled()
})
it.each([0, 500, 502])(
  'unknown %s preserves exact identity request and original key',
  async (code) => {
    vi.mocked(publicResumeApi.saveProfile).mockRejectedValueOnce(
      new ApiError(code, { code: 'TEST', message: '未知' }),
    )
    const { w } = await setup('profile')
    await confirm(w)
    await submit(w)
    const original = vi.mocked(publicResumeApi.saveProfile).mock.calls[0]
    expect(w.get('fieldset').element).toHaveProperty('disabled', true)
    await button(w, '重试原请求').trigger('click')
    await flushPromises()
    expect(vi.mocked(publicResumeApi.saveProfile).mock.calls[1]).toEqual(original)
  },
)
it.each([401, 403, 404])('write %s clears private entry details', async (code) => {
  vi.mocked(publicResumeApi.writeEntry).mockRejectedValueOnce(
    new ApiError(code, { code: 'TEST', message: '拒绝' }),
  )
  const { w } = await setup('entry')
  await confirm(w)
  await submit(w)
  expect(w.text()).not.toContain('合成私有经历')
  expect(w.find('form').exists()).toBe(false)
})
it.each([409, 429])('write %s prevents retries until status is reread', async (code) => {
  vi.mocked(publicResumeApi.writeEntry).mockRejectedValueOnce(
    new ApiError(code, { code: 'TEST', message: '变化' }),
  )
  const { w } = await setup('entry')
  await confirm(w)
  await submit(w)
  await submit(w)
  expect(publicResumeApi.writeEntry).toHaveBeenCalledTimes(1)
})
it('guest cannot read private identity but may read public page without login', async () => {
  const { w } = await setup('profile', false)
  expect(w.text()).toContain('登录后继续')
  expect(publicResumeApi.profile).not.toHaveBeenCalled()
  const visitor = await setup('visitor', false)
  expect(visitor.w.text()).toContain('合成公开名')
  expect(publicResumeApi.page).toHaveBeenCalled()
})
it('public page shows empty state and discards last content after a closed-page reread', async () => {
  const { w } = await setup('visitor', false)
  expect(w.text()).toContain('不表示此人没有参赛经验')
  vi.mocked(publicResumeApi.page).mockRejectedValueOnce(
    new ApiError(404, { code: 'NOT_FOUND', message: '不可访问' }),
  )
  await button(w, '重新读取公开内容').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain('合成公开名')
  expect(w.text()).toContain('未找到可访问的资料')
})
it('late entry receipt is ignored after logout', async () => {
  let finish!: (v: Awaited<ReturnType<typeof publicResumeApi.writeEntry>>) => void
  vi.mocked(publicResumeApi.writeEntry).mockReturnValue(
    new Promise((r) => {
      finish = r
    }),
  )
  const { w, session } = await setup('entry')
  await confirm(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  finish({ version: 1, contentVersion: 2, settingsVersion: 3, enabled: true })
  await flushPromises()
  expect(w.text()).not.toContain('发布回执已确认')
  expect(w.text()).not.toContain('合成私有经历')
})
function showPublicSample() {
  vi.mocked(publicResumeApi.page).mockResolvedValue({
    publicId: id,
    publicName: '<img src=x>',
    total: 1,
    page: 1,
    size: 20,
    items: [
      {
        title: '<script>evil</script>',
        source: null,
        verification: null,
        categoryCode: 'TECHNOLOGY',
        sourceType: 'USER_CLAIM',
        roleText: null,
        resultText: null,
        startDate: null,
        endDate: null,
        awards: [],
      },
    ],
  })
}
it('refuses to print stale published content after the owner revokes it', async () => {
  showPublicSample()
  const { w } = await setup('visitor', false)
  const print = vi.spyOn(globalThis, 'print').mockImplementation(() => {})
  try {
    expect(w.text()).toContain('<script>evil</script>')
    vi.mocked(publicResumeApi.page).mockRejectedValueOnce(
      new ApiError(404, { code: 'NOT_FOUND', message: '不可访问' }),
    )
    await button(w, '打印本页 / 存为 PDF').trigger('click')
    await flushPromises()
    expect(publicResumeApi.page).toHaveBeenCalledTimes(2)
    expect(w.text()).not.toContain('<script>evil</script>')
    expect(print).not.toHaveBeenCalled()
  } finally {
    print.mockRestore()
  }
})
it('public user text is literal and robots metadata is removed on unmount', async () => {
  showPublicSample()
  const { w } = await setup('visitor', false)
  expect(w.find('img').exists()).toBe(false)
  expect(w.find('script').exists()).toBe(false)
  expect(w.text()).toContain('<script>evil</script>')
  const before = document.head.querySelectorAll('meta[name=robots]').length
  expect(before).toBeGreaterThan(0)
  w.unmount()
  expect(document.head.querySelectorAll('meta[name=robots]').length).toBe(before - 1)
})

import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import { publicationApi } from './publication-api'
import { publicResumeApi, projectProfile, projectEntry } from './public-resume-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
vi.mock('./publication-api', async (original) => ({
  ...(await original<typeof import('./publication-api')>()),
  publicationApi: { context: vi.fn() },
}))
const id = '11111111-1111-4111-8111-111111111111'
const p = () => ({
  publicId: id,
  publicName: '合成公开名',
  version: 1,
  generation: 1,
  enabled: true,
  state: 'ENABLED',
  available: true,
})
const e = () => ({
  version: 1,
  contentVersion: 1,
  settingsVersion: 1,
  enabled: true,
  state: 'PUBLISHED',
  publicAvailable: true,
})
const content = () => ({
  title: '合成自述',
  categoryCode: 'TECHNOLOGY',
  sourceType: 'USER_CLAIM',
  roleText: null,
  resultText: null,
  startDate: null,
  endDate: null,
  awards: [],
})
const response = (data: unknown) => ({ data: { data } })
beforeEach(() => vi.resetAllMocks())
it.each([
  { available: false },
  { publicId: '1' },
  { generation: 2 },
  { publicName: '' },
  { state: 'PUBLIC' },
  { enabled: 'true' },
  { version: -1 },
])('rejects inconsistent profile %j', (change) =>
  expect(() => projectProfile({ ...p(), ...change })).toThrow(),
)
it('projects independent public identity and default-off state without private extras', () => {
  expect(
    projectProfile({
      publicId: null,
      publicName: '',
      version: 0,
      generation: 0,
      enabled: false,
      state: 'DISABLED',
      available: false,
    }),
  ).toHaveProperty('publicName', '')
  expect(projectProfile({ ...p(), email: 'private' })).not.toHaveProperty('email')
})
it.each([
  { publicAvailable: false },
  { version: 0 },
  { contentVersion: null },
  { state: 'PREPARED' },
  { enabled: false },
])('rejects inconsistent entry %j', (change) =>
  expect(() => projectEntry({ ...e(), ...change })).toThrow(),
)
it.each(['PAGE_DISABLED', 'RECONFIRM_REQUIRED', 'CONTENT_CHANGED', 'SETTINGS_CHANGED'])(
  'keeps inactive state %s unavailable',
  (state) =>
    expect(projectEntry({ ...e(), state, publicAvailable: false }).publicAvailable).toBe(false),
)
it('projects only public fields including self-claimed awards', async () => {
  vi.mocked(http.get).mockResolvedValue(
    response({
      publicId: id,
      publicName: '公开名',
      page: 1,
      size: 20,
      total: 1,
      ownerId: 'private',
      items: [
        {
          ...content(),
          email: 'private',
          awards: [
            {
              name: '合成奖项',
              levelText: '',
              awardedOn: null,
              sourceType: 'USER_CLAIM',
              fileId: 'private',
            },
          ],
        },
      ],
    }),
  )
  expect(JSON.stringify(await publicResumeApi.page(id))).not.toContain('private')
})
it.each([{ publicId: 'another' }, { total: -1 }, { page: 2 }, { items: [] }, { publicName: '' }])(
  'rejects incomplete visitor page %j',
  async (change) => {
    vi.mocked(http.get).mockResolvedValue(
      response({
        publicId: id,
        publicName: '合成',
        page: 1,
        size: 20,
        total: 1,
        items: [content()],
        ...change,
      }),
    )
    await expect(publicResumeApi.page(id)).rejects.toThrow()
  },
)
it.each([
  { sourceType: 'ORGANIZER_CONFIRM' },
  { roleText: {} },
  { startDate: '2026-02-30' },
  { awards: [{ name: '伪核验', sourceType: 'MATERIAL_REVIEW' }] },
])('refuses malformed public content %j', async (change) => {
  vi.mocked(http.get).mockResolvedValue(
    response({
      publicId: id,
      publicName: '合成',
      page: 1,
      size: 20,
      total: 1,
      items: [{ ...content(), ...change }],
    }),
  )
  await expect(publicResumeApi.page(id)).rejects.toThrow()
})
it('rejects a claimed publication that disagrees with current private preparation', async () => {
  vi.mocked(publicationApi.context).mockResolvedValue({
    title: '合成',
    currentVersion: 2,
    settings: {
      version: 1,
      contentVersion: 1,
      enabled: true,
      fields: [],
      state: 'STALE',
      publicAvailable: false,
    },
    content: null,
  })
  vi.mocked(http.get).mockResolvedValueOnce(response(p())).mockResolvedValueOnce(response(e()))
  await expect(publicResumeApi.context(id)).rejects.toThrow()
})
it.each([{ version: 2 }, { enabled: false }, { recordedAt: 'bad' }])(
  'requires exact profile receipt %j',
  async (change) => {
    vi.mocked(http.post).mockResolvedValue(
      response({
        publicId: id,
        version: 1,
        generation: 1,
        enabled: true,
        recordedAt: '2026-11-27T00:00:00Z',
        ...change,
      }),
    )
    await expect(
      publicResumeApi.saveProfile(
        {
          expectedVersion: 0,
          publicName: '合成',
          enabled: true,
          policyVersion: 'PUBLIC_RESUME_V1',
          consentAccepted: true,
        },
        'original-key',
      ),
    ).rejects.toThrow()
  },
)
it('binds publish receipt to all versions and uses separate withdrawal endpoint', async () => {
  const input = {
    expectedVersion: 0,
    expectedProfileVersion: 1,
    expectedContentVersion: 2,
    expectedSettingsVersion: 3,
    policyVersion: 'PUBLIC_RESUME_V1' as const,
    consentAccepted: true as const,
  }
  vi.mocked(http.post).mockResolvedValue(
    response({
      version: 1,
      contentVersion: 1,
      settingsVersion: 3,
      enabled: true,
      recordedAt: '2026-11-27T00:00:00Z',
    }),
  )
  await expect(publicResumeApi.writeEntry(id, input, 'key', true)).rejects.toThrow()
  vi.mocked(http.post).mockResolvedValue(
    response({
      version: 2,
      contentVersion: 2,
      settingsVersion: 3,
      enabled: false,
      recordedAt: '2026-11-27T00:00:00Z',
    }),
  )
  await publicResumeApi.writeEntry(id, { expectedVersion: 1 }, 'key', false)
  expect(http.post).toHaveBeenLastCalledWith(
    `/me/experiences/${id}/publication/withdraw`,
    { expectedVersion: 1 },
    { headers: { 'Idempotency-Key': 'key' } },
  )
})

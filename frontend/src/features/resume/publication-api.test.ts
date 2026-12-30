import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import { experienceApi } from './api'
import { publicationApi, type PublicationInput } from './publication-api'
import { item } from './testFixtures'

vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
vi.mock('./api', () => ({ experienceApi: { detail: vi.fn() } }))
const settings = () => ({
  version: 1,
  contentVersion: 1,
  enabled: true,
  fields: ['ROLE'],
  state: 'PREPARED',
  publicAvailable: false,
})
const content = () => ({
  title: item.title,
  categoryCode: item.categoryCode,
  sourceType: 'USER_CLAIM',
  roleText: '',
  resultText: null,
  startDate: null,
  endDate: null,
  awards: [],
})
const response = (data: unknown) => ({ data: { data } })
const input: PublicationInput = {
  expectedVersion: 0,
  expectedContentVersion: 1,
  enabled: true,
  fields: ['ROLE'],
  policyVersion: 'RESUME_PUBLICATION_V1',
  consentAccepted: true,
}
const receipt = () => ({
  version: 1,
  contentVersion: 1,
  enabled: true,
  recordedAt: '2026-11-26T00:00:00Z',
})
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(experienceApi.detail).mockResolvedValue(item)
  vi.mocked(http.get).mockResolvedValue(response({ settings: settings(), content: content() }))
  vi.mocked(http.post).mockResolvedValue(response(receipt()))
})
it('projects only allowed settings, preview and award properties', async () => {
  const s = { ...settings(), fields: ['AWARDS', 'ROLE'], ownerId: 'private' }
  const c = {
    ...content(),
    fileId: 'private',
    awards: [
      {
        name: '合成奖项',
        levelText: '',
        awardedOn: null,
        sourceType: 'USER_CLAIM',
        awardId: 'private',
        reviewNote: 'private',
      },
    ],
  }
  vi.mocked(http.get).mockResolvedValue(response({ settings: s, content: c, email: 'private' }))
  const value = await publicationApi.context(item.id)
  expect(value.settings.fields).toEqual(['ROLE', 'AWARDS'])
  expect(JSON.stringify(value)).not.toContain('private')
  expect(http.get).toHaveBeenCalledWith(`/me/experiences/${item.id}/publication-settings/preview`)
})
it.each([
  {
    version: 0,
    contentVersion: null,
    enabled: false,
    fields: [],
    state: 'DISABLED',
    publicAvailable: false,
  },
  { ...settings(), enabled: false, state: 'DISABLED' },
  { ...settings(), state: 'AGE_RESTRICTED' },
])('accepts a private non-preview state $state', async (s) => {
  vi.mocked(http.get).mockResolvedValue(response({ settings: s, content: null }))
  expect((await publicationApi.context(item.id)).content).toBeNull()
})
it('accepts retained older settings only as STALE', async () => {
  vi.mocked(experienceApi.detail).mockResolvedValue({ ...item, version: 2 })
  vi.mocked(http.get).mockResolvedValue(
    response({ settings: { ...settings(), state: 'STALE' }, content: null }),
  )
  expect((await publicationApi.context(item.id)).settings.state).toBe('STALE')
})
it.each([
  { publicAvailable: true },
  { publicAvailable: undefined },
  { enabled: 'true' },
  { version: -1 },
  { version: 1.5 },
  { version: Number.MAX_SAFE_INTEGER + 1 },
  { fields: ['ROLE', 'ROLE'] },
  { fields: [0] },
  { fields: ['FILES'] },
  { fields: [null] },
  { contentVersion: 2 },
  { contentVersion: null },
  { state: 'PUBLISHED' },
  { state: 'STALE' },
  { version: 0 },
])('rejects inconsistent or unsafe settings %j', async (change) => {
  vi.mocked(http.get).mockResolvedValue(
    response({ settings: { ...settings(), ...change }, content: content() }),
  )
  await expect(publicationApi.context(item.id)).rejects.toThrow()
})
it.each([
  { title: '另一条经历' },
  { categoryCode: 'SPORTS' },
  { sourceType: 'ORGANIZER_CONFIRM' },
  { roleText: undefined },
  { resultText: '未授权的成果' },
  { startDate: '2026-11-01' },
  { awards: [{ name: '未授权奖项' }] },
])('rejects changed or unselected preview content %j', async (change) => {
  vi.mocked(http.get).mockResolvedValue(
    response({ settings: settings(), content: { ...content(), ...change } }),
  )
  await expect(publicationApi.context(item.id)).rejects.toThrow()
})
it('rejects content in a disabled state rather than retaining it', async () => {
  vi.mocked(http.get).mockResolvedValue(
    response({
      settings: { ...settings(), enabled: false, state: 'DISABLED' },
      content: content(),
    }),
  )
  await expect(publicationApi.context(item.id)).rejects.toThrow()
})
it.each([
  { version: 2 },
  { contentVersion: 2 },
  { enabled: false },
  { recordedAt: 'bad' },
  { version: '1' },
])('rejects a receipt that cannot confirm this exact command %j', async (change) => {
  vi.mocked(http.post).mockResolvedValue(response({ ...receipt(), ...change }))
  await expect(publicationApi.save(item.id, input, 'fixed-operation-key')).rejects.toThrow()
})
it('posts the exact input and key and returns only its confirmed receipt', async () => {
  expect(await publicationApi.save(item.id, input, 'fixed-operation-key')).toEqual(receipt())
  expect(http.post).toHaveBeenCalledWith(`/me/experiences/${item.id}/publication-settings`, input, {
    headers: { 'Idempotency-Key': 'fixed-operation-key' },
  })
})

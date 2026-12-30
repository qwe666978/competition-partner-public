import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import { evidenceApi, fileIssue, saveEvidence } from './evidence-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
const id = '11111111-1111-4111-8111-111111111111',
  fileId = '22222222-2222-4222-8222-222222222222'
const item = {
  id: fileId,
  experienceId: id,
  version: 2,
  awardId: null,
  mediaType: 'image/png' as const,
  byteSize: 3,
  createdAt: '2026-11-25T00:00:00Z',
}
const file = () => new File(['abc'], 'private-name.png', { type: 'image/png' })
beforeEach(() => vi.resetAllMocks())
it('validates empty unsupported zero and oversized local selection', () => {
  expect(fileIssue(null)).toContain('请选择')
  expect(fileIssue(new File([], 'empty.png', { type: 'image/png' }))).toContain('不能为空')
  expect(fileIssue(new File(['abc'], 'x.html', { type: 'text/html' }))).toContain('仅支持')
  const large = file()
  Object.defineProperty(large, 'size', { value: 10485761 })
  expect(fileIssue(large)).toContain('10MB')
  expect(fileIssue(file())).toBe('')
})
it('projects exact version list and never returns internal server fields', async () => {
  vi.mocked(http.get).mockResolvedValue({
    data: { data: { experienceId: id, version: 2, files: [{ ...item, storageKey: 'private' }] } },
  })
  expect(await evidenceApi.read(id, 2)).toEqual({ experienceId: id, version: 2, files: [item] })
  expect(http.get).toHaveBeenCalledWith(`/me/experiences/${id}/revisions/2/evidence`)
})
it.each([
  'wrong-version',
  'wrong-owner',
  'duplicate',
  'too-many',
  'invalid-type',
  'unsafe-size',
  'award',
  'time',
])('rejects %s list', async (defect) => {
  let files: unknown[] = [item]
  let version = 2
  let experienceId = id
  if (defect === 'wrong-version') version = 3
  if (defect === 'wrong-owner') experienceId = 'foreign'
  if (defect === 'duplicate') files = [item, item]
  if (defect === 'too-many') files = Array(6).fill(item)
  if (defect === 'invalid-type') files = [{ ...item, mediaType: 'text/html' }]
  if (defect === 'unsafe-size') files = [{ ...item, byteSize: 10485761 }]
  if (defect === 'award') files = [{ ...item, awardId: 'bad' }]
  if (defect === 'time') files = [{ ...item, createdAt: 'bad' }]
  vi.mocked(http.get).mockResolvedValue({ data: { data: { experienceId, version, files } } })
  await expect(evidenceApi.read(id, 2)).rejects.toThrow()
})
it('multipart has only file and metadata, fixed filename and original operation key', async () => {
  vi.mocked(http.post).mockResolvedValue({ data: { data: item } })
  expect(await evidenceApi.upload(id, 2, file(), null, 'key', [])).toEqual(item)
  const [path, form, config] = vi.mocked(http.post).mock.calls[0]!
  expect(path).toBe(`/me/experiences/${id}/revisions/2/evidence`)
  expect(config).toEqual({ headers: { 'Idempotency-Key': 'key' } })
  const data = form as FormData
  expect([...data.keys()]).toEqual(['metadata', 'file'])
  expect((data.get('file') as File).name).toBe('evidence-upload')
  expect(await (data.get('metadata') as Blob).text()).toBe('{"awardId":null}')
})
it.each(['version', 'size', 'type', 'award', 'already-read'])(
  'rejects wrong %s upload receipt',
  async (defect) => {
    const changed = {
      ...item,
      ...(defect === 'version'
        ? { version: 3 }
        : defect === 'size'
          ? { byteSize: 4 }
          : defect === 'type'
            ? { mediaType: 'application/pdf' }
            : defect === 'award'
              ? { awardId: fileId }
              : {}),
    }
    vi.mocked(http.post).mockResolvedValue({ data: { data: changed } })
    await expect(
      evidenceApi.upload(id, 2, file(), null, 'key', defect === 'already-read' ? [item] : []),
    ).rejects.toThrow()
  },
)
it('downloads only known route with blob content and safe response headers', async () => {
  const blob = new Blob(['abc'], { type: 'image/png' })
  vi.mocked(http.get).mockResolvedValue({
    data: blob,
    headers: {
      'x-content-type-options': 'nosniff',
      'content-disposition': 'attachment; filename="synthetic.png"',
    },
  })
  expect(await evidenceApi.download(item)).toBe(blob)
  expect(http.get).toHaveBeenCalledWith(
    `/me/experiences/${id}/revisions/2/evidence/${fileId}/download`,
    { responseType: 'blob' },
  )
})
it.each(['size', 'type', 'header'])('rejects %s download mismatch', async (defect) => {
  vi.mocked(http.get).mockResolvedValue({
    data: new Blob([defect === 'size' ? 'abcdef' : 'abc'], {
      type: defect === 'type' ? 'text/html' : 'image/png',
    }),
    headers: {
      'x-content-type-options': 'nosniff',
      'content-disposition': defect === 'header' ? 'inline' : 'attachment;',
    },
  })
  await expect(evidenceApi.download(item)).rejects.toThrow()
})
it('releases blob URL and uses generated filename only', () => {
  const create = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:synthetic'),
    revoke = vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => {})
  const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
    this: HTMLAnchorElement,
  ) {
    expect(this.download).toBe(`evidence-${fileId}.png`)
    expect(this.href).toBe('blob:synthetic')
  })
  try {
    saveEvidence(new Blob(['abc'], { type: 'image/png' }), item)
    expect(revoke).toHaveBeenCalledWith('blob:synthetic')
    expect(document.querySelector('a[download]')).toBeNull()
  } finally {
    create.mockRestore()
    revoke.mockRestore()
    click.mockRestore()
  }
})

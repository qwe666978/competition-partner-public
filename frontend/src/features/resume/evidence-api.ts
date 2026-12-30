import { ApiError, http } from '../../api/http'
import { awardApi } from './award-api'

export const evidenceTypes = {
  'application/pdf': 'PDF',
  'image/jpeg': 'JPEG',
  'image/png': 'PNG',
} as const
export interface EvidenceItem {
  id: string
  experienceId: string
  version: number
  awardId: string | null
  mediaType: keyof typeof evidenceTypes
  byteSize: number
  createdAt: string
}
export interface EvidenceView {
  experienceId: string
  version: number
  files: EvidenceItem[]
}
const uuid = (v: unknown): v is string =>
  typeof v === 'string' && /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(v)
const base = (id: string, version: number) =>
  `/me/experiences/${encodeURIComponent(id)}/revisions/${version}/evidence`
const invalid = () =>
  new ApiError(502, {
    code: 'EVIDENCE_CONTRACT_INVALID',
    message: '材料回执或下载内容无法完整核对，请重新读取。',
  })
export function validEvidence(v: unknown, id: string, version: number): v is EvidenceItem {
  if (!v || typeof v !== 'object') return false
  const x = v as EvidenceItem
  return (
    uuid(x.id) &&
    x.experienceId === id &&
    x.version === version &&
    (x.awardId === null || uuid(x.awardId)) &&
    Object.hasOwn(evidenceTypes, x.mediaType) &&
    Number.isSafeInteger(x.byteSize) &&
    x.byteSize >= 1 &&
    x.byteSize <= 10485760 &&
    typeof x.createdAt === 'string' &&
    /Z$/.test(x.createdAt) &&
    Number.isFinite(Date.parse(x.createdAt))
  )
}
const project = (x: EvidenceItem): EvidenceItem => ({
  id: x.id,
  experienceId: x.experienceId,
  version: x.version,
  awardId: x.awardId,
  mediaType: x.mediaType,
  byteSize: x.byteSize,
  createdAt: x.createdAt,
})
export function fileIssue(file: File | null) {
  if (!file) return '请选择一份材料。'
  if (!Object.hasOwn(evidenceTypes, file.type))
    return '仅支持 PDF、JPEG 或 PNG；无法识别类型时请重新导出文件。'
  if (file.size < 1 || file.size > 10485760) return '材料不能为空，单份最多10MB。'
  return ''
}
export const evidenceApi = {
  async read(id: string, version: number): Promise<EvidenceView> {
    if (!Number.isSafeInteger(version) || version < 1)
      throw new ApiError(400, { code: 'INVALID_VERSION', message: '请选择明确的经历版本。' })
    const x = (await http.get<{ data: EvidenceView }>(base(id, version))).data.data
    if (
      !x ||
      x.experienceId !== id ||
      x.version !== version ||
      !Array.isArray(x.files) ||
      x.files.length > 5 ||
      !x.files.every((f) => validEvidence(f, id, version)) ||
      new Set(x.files.map((f) => f.id)).size !== x.files.length
    )
      throw invalid()
    return { experienceId: id, version, files: x.files.map(project) }
  },
  async context(id: string, version: number) {
    const [view, awards] = await Promise.all([
      evidenceApi.read(id, version),
      awardApi.read(id, version),
    ])
    if (
      view.files.some(
        (f) => f.awardId !== null && !awards.awards.some((a) => a.awardId === f.awardId),
      )
    )
      throw invalid()
    return { view, awards: awards.awards }
  },
  async upload(
    id: string,
    version: number,
    file: File,
    awardId: string | null,
    key: string,
    previous: EvidenceItem[],
  ) {
    if (fileIssue(file))
      throw new ApiError(400, { code: 'EVIDENCE_INVALID', message: fileIssue(file) })
    const form = new FormData()
    form.append('metadata', new Blob([JSON.stringify({ awardId })], { type: 'application/json' }))
    // The filename is intentionally generic; the backend never uses it as a path or download name.
    form.append('file', file, 'evidence-upload')
    const x: unknown = (
      await http.post<{ data: unknown }>(base(id, version), form, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
    if (
      !validEvidence(x, id, version) ||
      x.awardId !== awardId ||
      x.byteSize !== file.size ||
      x.mediaType !== file.type ||
      previous.some((f) => f.id === x.id)
    )
      throw invalid()
    return project(x)
  },
  async download(item: EvidenceItem) {
    const response = await http.get<Blob>(
      base(item.experienceId, item.version) + '/' + encodeURIComponent(item.id) + '/download',
      { responseType: 'blob' },
    )
    if (
      !(response.data instanceof Blob) ||
      response.data.size !== item.byteSize ||
      response.data.type !== item.mediaType ||
      response.headers['x-content-type-options'] !== 'nosniff' ||
      !String(response.headers['content-disposition'] ?? '').startsWith('attachment;')
    )
      throw invalid()
    return response.data
  },
}
export function saveEvidence(blob: Blob, item: Pick<EvidenceItem, 'id' | 'mediaType'>) {
  const url = URL.createObjectURL(blob),
    a = document.createElement('a')
  a.href = url
  a.download = `evidence-${item.id}.${item.mediaType === 'application/pdf' ? 'pdf' : item.mediaType === 'image/png' ? 'png' : 'jpg'}`
  document.body.append(a)
  try {
    a.click()
  } finally {
    a.remove()
    URL.revokeObjectURL(url)
  }
}

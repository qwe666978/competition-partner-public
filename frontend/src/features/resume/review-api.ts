import { ApiError, http } from '../../api/http'
import { validAward, type Award } from './award-model'
import { evidenceApi, evidenceTypes } from './evidence-api'
import { projectConclusion, type ReviewConclusion } from './decision-api'
export interface ReviewRow {
  id: string
  experienceId: string
  contentVersion: number
  awardId: string | null
  status: 'PENDING' | 'WITHDRAWN' | 'APPROVED' | 'REJECTED'
  requestVersion: number
  policyVersion: 'EVIDENCE_REVIEW_V1'
  consentedAt: string
  withdrawnAt: string | null
}
export interface SelectedFile {
  fileId: string
  mediaType: keyof typeof evidenceTypes
  byteSize: number
  createdAt: string
}
export interface Task {
  id: string
  contentVersion: number
  targetKind: 'EXPERIENCE' | 'AWARD'
  requestVersion: number
  consentedAt: string
  claimed: boolean
}
export interface ReviewDetail {
  task: Task
  content: {
    title: string
    categoryCode: string
    roleText: string | null
    resultText: string | null
    startDate: string | null
    endDate: string | null
  }
  award: Award | null
  files: SelectedFile[]
}
export interface SubmitReview {
  awardId: string | null
  policyVersion: 'EVIDENCE_REVIEW_V1'
  fileIds: string[]
  consentAccepted: true
}
export const uuid = (x: unknown): x is string =>
  typeof x === 'string' && /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(x)
const integer = (x: unknown): x is number => Number.isSafeInteger(x) && (x as number) >= 1
const time = (x: unknown): x is string =>
  typeof x === 'string' && /Z$/.test(x) && Number.isFinite(Date.parse(x))
const invalid = () =>
  new ApiError(502, {
    code: 'REVIEW_CONTRACT_INVALID',
    message: '审核资料或回执无法完整核对，请重新读取。',
  })
const own = (id: string, v: number) =>
  `/me/experiences/${encodeURIComponent(id)}/revisions/${v}/evidence-reviews`
const tasks = '/admin/evidence-review-tasks'
export function validRow(x: ReviewRow, id: string, v: number) {
  return (
    !!x &&
    uuid(x.id) &&
    x.experienceId === id &&
    x.contentVersion === v &&
    (x.awardId === null || uuid(x.awardId)) &&
    integer(x.requestVersion) &&
    x.policyVersion === 'EVIDENCE_REVIEW_V1' &&
    time(x.consentedAt) &&
    ((x.status === 'PENDING' && x.withdrawnAt === null) ||
      (['APPROVED', 'REJECTED'].includes(x.status) &&
        x.requestVersion >= 3 &&
        x.withdrawnAt === null) ||
      (x.status === 'WITHDRAWN' && time(x.withdrawnAt)))
  )
}
const row = (x: ReviewRow): ReviewRow => ({
  id: x.id,
  experienceId: x.experienceId,
  contentVersion: x.contentVersion,
  awardId: x.awardId,
  status: x.status,
  requestVersion: x.requestVersion,
  policyVersion: x.policyVersion,
  consentedAt: x.consentedAt,
  withdrawnAt: x.withdrawnAt,
})
function file(x: SelectedFile) {
  return (
    !!x &&
    uuid(x.fileId) &&
    Object.hasOwn(evidenceTypes, x.mediaType) &&
    integer(x.byteSize) &&
    x.byteSize <= 10485760 &&
    time(x.createdAt)
  )
}
const selected = (x: SelectedFile): SelectedFile => ({
  fileId: x.fileId,
  mediaType: x.mediaType,
  byteSize: x.byteSize,
  createdAt: x.createdAt,
})
function validTask(x: Task) {
  return (
    !!x &&
    uuid(x.id) &&
    integer(x.contentVersion) &&
    integer(x.requestVersion) &&
    ['EXPERIENCE', 'AWARD'].includes(x.targetKind) &&
    time(x.consentedAt) &&
    typeof x.claimed === 'boolean'
  )
}
const task = (x: Task): Task => ({
  id: x.id,
  contentVersion: x.contentVersion,
  targetKind: x.targetKind,
  requestVersion: x.requestVersion,
  consentedAt: x.consentedAt,
  claimed: x.claimed,
})
function pageCheck<T>(
  x: { items: T[]; total: number; page: number; size: number },
  p: number,
  size: number,
  valid: (v: T) => boolean,
) {
  if (
    !x ||
    x.page !== p ||
    x.size !== size ||
    !Number.isSafeInteger(x.total) ||
    x.total < 0 ||
    !Array.isArray(x.items) ||
    x.items.length !== Math.min(size, Math.max(0, x.total - (p - 1) * size)) ||
    !x.items.every(valid) ||
    new Set(x.items.map((v) => (v as { id: string }).id)).size !== x.items.length
  )
    throw invalid()
}
export const reviewApi = {
  async ownerContext(id: string, v: number, p = 1) {
    const [evidence, list] = await Promise.all([
      evidenceApi.context(id, v),
      reviewApi.list(id, v, p),
    ])
    return { ...evidence, list }
  },
  async list(id: string, v: number, p = 1) {
    const x = (
      await http.get<{ data: { items: ReviewRow[]; total: number; page: number; size: number } }>(
        own(id, v),
        { params: { page: p, size: 20 } },
      )
    ).data.data
    pageCheck(x, p, 20, (r) => validRow(r, id, v))
    return { total: x.total, page: x.page, size: x.size, items: x.items.map(row) }
  },
  async detail(id: string, v: number, r: string) {
    const x = (
      await http.get<{
        data: { request: ReviewRow; files: SelectedFile[]; conclusion: ReviewConclusion | null }
      }>(own(id, v) + '/' + encodeURIComponent(r))
    ).data.data
    if (
      !x ||
      !validRow(x.request, id, v) ||
      x.request.id !== r ||
      !Array.isArray(x.files) ||
      !x.files.length ||
      x.files.length > 5 ||
      !x.files.every(file) ||
      new Set(x.files.map((f) => f.fileId)).size !== x.files.length
    )
      throw invalid()
    return {
      request: row(x.request),
      files: x.files.map(selected),
      conclusion: projectConclusion(x.conclusion, x.request.status),
    }
  },
  async submit(id: string, v: number, b: SubmitReview, key: string) {
    const x = (
      await http.post<{
        data: { requestId: string; requestVersion: number; status: string; recordedAt: string }
      }>(own(id, v), b, { headers: { 'Idempotency-Key': key } })
    ).data.data
    if (
      !x ||
      !uuid(x.requestId) ||
      x.requestVersion !== 1 ||
      x.status !== 'PENDING' ||
      !time(x.recordedAt)
    )
      throw invalid()
    return { requestId: x.requestId, requestVersion: x.requestVersion, status: x.status }
  },
  async withdraw(id: string, v: number, r: string, expected: number, key: string) {
    const x = (
      await http.post<{
        data: { requestId: string; requestVersion: number; status: string; recordedAt: string }
      }>(
        own(id, v) + '/' + encodeURIComponent(r) + '/withdraw',
        { expectedRequestVersion: expected },
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
    if (
      !x ||
      x.requestId !== r ||
      x.requestVersion !== expected + 1 ||
      x.status !== 'WITHDRAWN' ||
      !time(x.recordedAt)
    )
      throw invalid()
    return { requestId: x.requestId, requestVersion: x.requestVersion, status: x.status }
  },
  async queue(scope: string, p = 1) {
    const x = (
      await http.get<{ data: { items: Task[]; total: number; page: number; size: number } }>(
        tasks,
        { params: { scope, page: p, size: 20 } },
      )
    ).data.data
    pageCheck(x, p, 20, (r) => validTask(r) && r.claimed === (scope === 'MINE'))
    return { total: x.total, page: x.page, size: x.size, items: x.items.map(task) }
  },
  async claim(r: string, v: number, key: string) {
    const x = (
      await http.post<{ data: { requestId: string; requestVersion: number; claimedAt: string } }>(
        tasks + '/' + encodeURIComponent(r) + '/claim',
        { expectedRequestVersion: v },
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
    if (!x || x.requestId !== r || x.requestVersion !== v + 1 || !time(x.claimedAt)) throw invalid()
    return { requestId: x.requestId, requestVersion: x.requestVersion }
  },
  async task(r: string): Promise<ReviewDetail> {
    const x = (await http.get<{ data: ReviewDetail }>(tasks + '/' + encodeURIComponent(r))).data
      .data
    if (
      !x ||
      !validTask(x.task) ||
      x.task.id !== r ||
      !x.task.claimed ||
      !x.content ||
      typeof x.content.title !== 'string' ||
      typeof x.content.categoryCode !== 'string' ||
      !Array.isArray(x.files) ||
      !x.files.length ||
      x.files.length > 5 ||
      !x.files.every(file) ||
      new Set(x.files.map((f) => f.fileId)).size !== x.files.length
    )
      throw invalid()
    const c = x.content
    if (x.task.targetKind === 'AWARD') {
      if (
        !validAward(x.award) ||
        c.roleText !== null ||
        c.resultText !== null ||
        c.startDate !== null ||
        c.endDate !== null
      )
        throw invalid()
    } else if (
      x.award !== null ||
      typeof c.roleText !== 'string' ||
      typeof c.resultText !== 'string'
    )
      throw invalid()
    return {
      task: task(x.task),
      content: {
        title: c.title,
        categoryCode: c.categoryCode,
        roleText: c.roleText,
        resultText: c.resultText,
        startDate: c.startDate,
        endDate: c.endDate,
      },
      award:
        x.award === null
          ? null
          : {
              awardId: x.award.awardId,
              name: x.award.name,
              levelText: x.award.levelText,
              awardedOn: x.award.awardedOn,
              sourceType: x.award.sourceType,
              createdAt: x.award.createdAt,
            },
      files: x.files.map(selected),
    }
  },
  async download(r: string, f: SelectedFile) {
    const x = await http.get<Blob>(
      tasks + '/' + encodeURIComponent(r) + '/files/' + encodeURIComponent(f.fileId) + '/download',
      { responseType: 'blob' },
    )
    if (
      !(x.data instanceof Blob) ||
      x.data.size !== f.byteSize ||
      x.data.type !== f.mediaType ||
      x.headers['x-content-type-options'] !== 'nosniff' ||
      !String(x.headers['content-disposition'] ?? '').startsWith('attachment;')
    )
      throw invalid()
    return x.data
  },
}

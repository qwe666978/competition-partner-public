import { ApiError, http } from '../../../api/http'
export const statuses = {
  NEEDS_CONFIRMATION: '条件待确认',
  EXCLUDED: '部分条件不满足',
  DOMAIN_UNSUPPORTED: '该领域暂不支持匹配',
}
export interface Preview {
  teamId: string
  recruitmentVersion: number
  positionCode: string
  evaluatedAt: string
  ruleVersion: string
  status: keyof typeof statuses
  message: string
}
export function context(id: unknown, code: unknown, query: Record<string, unknown>) {
  const version = query.expectedRecruitmentVersion
  if (
    typeof id !== 'string' ||
    !/^[1-9][0-9]{0,18}$/.test(id) ||
    BigInt(id) <= 0n ||
    BigInt(id) > 9223372036854775807n ||
    typeof code !== 'string' ||
    !/^[A-Za-z0-9_-]{1,40}$/.test(code) ||
    Object.keys(query).length !== 1 ||
    typeof version !== 'string' ||
    !/^[1-9][0-9]*$/.test(version) ||
    !Number.isSafeInteger(Number(version))
  )
    throw new ApiError(400, {
      code: 'INVALID_PREVIEW_CONTEXT',
      message: '预览地址或版本无效，请返回招募详情重新选择岗位。',
    })
  return { id, code, version: Number(version) }
}
export async function readPreview(input: ReturnType<typeof context>): Promise<Preview> {
  const v: unknown = (
    await http.get(
      `/me/matches/teams/${encodeURIComponent(input.id)}/positions/${encodeURIComponent(input.code)}`,
      { params: { expectedRecruitmentVersion: input.version } },
    )
  ).data.data
  const keys = [
    'teamId',
    'recruitmentVersion',
    'positionCode',
    'evaluatedAt',
    'ruleVersion',
    'status',
    'message',
  ]
  if (
    !v ||
    typeof v !== 'object' ||
    Object.keys(v).length !== keys.length ||
    !keys.every((k) => Object.hasOwn(v, k))
  )
    throw invalid()
  const p = v as Preview
  if (
    p.teamId !== input.id ||
    p.positionCode !== input.code ||
    p.recruitmentVersion !== input.version ||
    typeof p.status !== 'string' ||
    !Object.hasOwn(statuses, p.status) ||
    p.ruleVersion !== 'rule-v1' ||
    typeof p.evaluatedAt !== 'string' ||
    !/^\d{4}-\d{2}-\d{2}T.*Z$/.test(p.evaluatedAt) ||
    !Number.isFinite(Date.parse(p.evaluatedAt)) ||
    typeof p.message !== 'string' ||
    !p.message.trim() ||
    p.message.length > 500
  )
    throw invalid()
  return {
    teamId: p.teamId,
    recruitmentVersion: p.recruitmentVersion,
    positionCode: p.positionCode,
    evaluatedAt: p.evaluatedAt,
    ruleVersion: p.ruleVersion,
    status: p.status,
    message: p.message,
  }
}
function invalid() {
  return new ApiError(502, {
    code: 'PREVIEW_CONTRACT_INVALID',
    message: '预览结果无法完整核对，请重新读取；不会显示未经确认的数据。',
  })
}

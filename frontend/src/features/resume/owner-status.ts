import { ApiError, http } from '../../api/http'
import type { Experience } from './model'

const labels = {
  NONE: '本版材料未送审',
  PENDING: '本版材料审核中',
  WITHDRAWN: '本版审核已撤回',
  REJECTED: '本版材料未通过',
  APPROVED: '本版材料审核通过',
}

export interface OwnerStatus {
  id: string
  version: number
  publiclyVisible: boolean
  materialReview: keyof typeof labels
}

export function reviewLabel(status: OwnerStatus) {
  return labels[status.materialReview]
}

// 每一页只追加一次批量查询。核对编号和版本后才展示，避免给新版套上旧版标记。
// 与页面主请求共用 usePageRead 的账号、翻页、路由和卸载隔离。
export async function readOwnerStatuses(items: Experience[]) {
  const result = new Map<string, OwnerStatus>()
  if (!items.length) return result
  const versions = new Map(items.map((item) => [item.id, item.version]))
  const params = new URLSearchParams()
  for (const item of items) params.append('id', item.id)
  try {
    const response = await http.get<{ data: OwnerStatus[] }>('/me/experiences/statuses', { params })
    const rows = response.data.data
    if (!Array.isArray(rows) || rows.length !== items.length) return null
    for (const row of rows) {
      if (
        !row ||
        !versions.has(row.id) ||
        versions.get(row.id) !== row.version ||
        result.has(row.id) ||
        typeof row.publiclyVisible !== 'boolean' ||
        typeof row.materialReview !== 'string' ||
        !Object.hasOwn(labels, row.materialReview)
      )
        return null
      result.set(row.id, row)
    }
    return result
  } catch (error) {
    if (error instanceof ApiError && (error.status === 401 || error.status === 403)) throw error
    // 超时、网络中断或两次读取之间内容变化时，不推断可见性和审核结论。
    return null
  }
}

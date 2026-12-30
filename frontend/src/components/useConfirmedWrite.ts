import { watch } from 'vue'
import { http } from '../api/http'
import type { usePageRead } from '../features/competition/moderation/usePageRead'
import { useWorkspaceAction } from './useWorkspaceAction'

/** 同一页面身份、请求地址和内容完全相同时，网络重试复用操作键。敏感内容只在当前组件内存中短暂停留。 */
export function useConfirmedWrite(page: ReturnType<typeof usePageRead>) {
  const action = useWorkspaceAction(page)
  let previous: { payload: string; key: string } | undefined
  watch(
    () => page.session.authGeneration,
    () => {
      previous = undefined
    },
  )
  async function write(
    path: string,
    body: object,
    message: string,
    method: 'PUT' | 'POST' = 'POST',
    refresh = true,
  ) {
    if (action.busy.value || !page.session.user) return false
    const payload = JSON.stringify([method, path, body])
    if (previous?.payload !== payload) previous = { payload, key: globalThis.crypto.randomUUID() }
    const key = previous.key
    const ok = await action.perform(
      () => http.request({ method, url: path, data: body, headers: { 'Idempotency-Key': key } }),
      message,
      refresh,
    )
    if (ok && previous?.key === key) previous = undefined
    return ok
  }
  return { ...action, write }
}

import { reactive, watch, onBeforeUnmount } from 'vue'
import { ApiError, errorMessage } from '../../api/http'
export function useReviewWrite(
  identity: () => string,
  denied: (code: number, message: string) => void,
) {
  const state = reactive({
    busy: false,
    confirmed: false,
    uncertain: false,
    blocked: false,
    done: false,
    message: '',
  })
  let generation = 0,
    frozen: { execute: (key: string) => Promise<string>; key: string } | null = null
  function reset() {
    generation++
    frozen = null
    Object.assign(state, {
      busy: false,
      confirmed: false,
      uncertain: false,
      blocked: false,
      done: false,
      message: '',
    })
  }
  watch(identity, reset, { flush: 'sync' })
  onBeforeUnmount(() => generation++)
  async function run(execute?: (key: string) => Promise<string>) {
    if (state.busy || state.blocked || state.done || (!state.uncertain && !state.confirmed)) return
    if (!frozen) {
      if (!execute) return
      frozen = { execute, key: crypto.randomUUID() }
    }
    const token = generation,
      who = identity(),
      command = frozen
    state.busy = true
    state.message = ''
    try {
      const message = await command.execute(command.key)
      if (token === generation && who === identity()) {
        state.message = message
        state.done = true
        state.uncertain = false
        state.confirmed = false
        frozen = null
      }
    } catch (e) {
      if (token !== generation || who !== identity()) return
      state.message = errorMessage(e)
      state.confirmed = false
      const code = e instanceof ApiError ? e.status : 0
      if ([401, 403, 404].includes(code)) {
        frozen = null
        state.uncertain = false
        denied(code, state.message)
      } else if (code === 0 || code >= 500) {
        state.uncertain = true
        state.message += ' 结果尚未确认，只能手动重试原请求和原操作键。'
      } else {
        frozen = null
        state.uncertain = false
        if (code === 409 || code === 429) {
          state.blocked = true
          state.message += ' 请重新读取后核对。'
        }
      }
    } finally {
      if (token === generation && who === identity()) state.busy = false
    }
  }
  return { state, run, reset }
}

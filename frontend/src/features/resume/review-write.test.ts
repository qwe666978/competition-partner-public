import { it, expect, vi, afterEach } from 'vitest'
import { defineComponent, ref } from 'vue'
import { mount, flushPromises } from '@vue/test-utils'
import { useReviewWrite } from './useReviewWrite'
import { ApiError } from '../../api/http'
const wrappers: ReturnType<typeof mount>[] = []
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
function setup() {
  const identity = ref('owner-A'),
    denied = vi.fn()
  let command!: ReturnType<typeof useReviewWrite>
  const wrapper = mount(
    defineComponent({
      setup() {
        command = useReviewWrite(() => identity.value, denied)
        return () => null
      },
    }),
  )
  wrappers.push(wrapper)
  return { command, identity, denied, wrapper }
}
it('requires explicit confirmation and blocks after success', async () => {
  const { command } = setup(),
    call = vi.fn().mockResolvedValue('回执')
  await command.run(call)
  expect(call).not.toHaveBeenCalled()
  command.state.confirmed = true
  await command.run(call)
  await command.run(call)
  expect(call).toHaveBeenCalledTimes(1)
  expect(command.state.done).toBe(true)
})
it.each([0, 500, 502])('unknown %s retains original callback and key', async (status) => {
  const { command } = setup(),
    call = vi
      .fn()
      .mockRejectedValueOnce(new ApiError(status, { code: 'UNKNOWN', message: '未知' }))
      .mockResolvedValue('原回执')
  command.state.confirmed = true
  await command.run(call)
  expect(command.state.uncertain).toBe(true)
  await command.run()
  expect(call.mock.calls[1]).toEqual(call.mock.calls[0])
  expect(command.state.done).toBe(true)
})
it.each([401, 403, 404])(
  'denied %s clears frozen request and notifies private page',
  async (status) => {
    const { command, denied } = setup()
    command.state.confirmed = true
    await command.run(
      vi.fn().mockRejectedValue(new ApiError(status, { code: 'DENIED', message: '拒绝' })),
    )
    expect(denied).toHaveBeenCalledWith(status, '拒绝')
    expect(command.state.uncertain).toBe(false)
  },
)
it.each([409, 429])('%s blocks until explicit reset', async (status) => {
  const { command } = setup(),
    call = vi.fn().mockRejectedValue(new ApiError(status, { code: 'CHANGED', message: '变化' }))
  command.state.confirmed = true
  await command.run(call)
  command.state.confirmed = true
  await command.run(call)
  expect(call).toHaveBeenCalledTimes(1)
  command.reset()
  expect(command.state.blocked).toBe(false)
  expect(command.state.confirmed).toBe(false)
})
it('identity change discards late successful response', async () => {
  const { command, identity } = setup()
  let finish!: (s: string) => void
  command.state.confirmed = true
  const pending = command.run(() => new Promise((r) => (finish = r)))
  identity.value = 'owner-B'
  await flushPromises()
  finish('旧账号秘密')
  await pending
  expect(command.state.message).toBe('')
  expect(command.state.done).toBe(false)
})
it('unmount discards late result', async () => {
  const { command, wrapper } = setup()
  let finish!: (s: string) => void
  command.state.confirmed = true
  const pending = command.run(() => new Promise((r) => (finish = r)))
  wrapper.unmount()
  finish('旧响应')
  await pending
  expect(command.state.done).toBe(false)
})

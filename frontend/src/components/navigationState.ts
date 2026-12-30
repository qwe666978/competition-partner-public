import { provide, watch, type InjectionKey } from 'vue'
import { useSessionStore } from '../stores/session'

// 只记录静态分组的展开状态。返回列表时可继续选择，不把账号、路线或表单写入本地存储。
export const navigationState: InjectionKey<() => Map<string, boolean>> = Symbol('navigationState')
export function provideNavigationState() {
  const session = useSessionStore()
  let current = new Map<string, boolean>()
  watch(
    [() => session.user?.id, () => session.authGeneration],
    () => {
      // 正在卸载的旧页面只能写回旧 Map。
      current = new Map()
    },
    { flush: 'sync' },
  )
  provide(navigationState, () => current)
}

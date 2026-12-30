import { onBeforeRouteLeave } from 'vue-router'
import { useSessionStore } from '../../stores/session'

// 返回按钮、浏览器后退和站内链接走同一条离开检查。注销后不拦截登录页。
export function useSettingsLeave(saving: () => boolean, changed: () => boolean) {
  const session = useSessionStore()
  onBeforeRouteLeave(() => {
    if (!session.user) return true
    if (saving()) return false
    return !changed() || window.confirm('本页有未保存的设置。确定放弃修改并离开？')
  })
}

// 只在表单所在页面的内存中比较。读到服务器结果、保存成功或清空身份时更新基准。
export function useSettingsForm(saving: () => boolean, values: () => unknown) {
  let baseline = JSON.stringify(values())
  useSettingsLeave(saving, () => JSON.stringify(values()) !== baseline)
  return () => {
    baseline = JSON.stringify(values())
  }
}

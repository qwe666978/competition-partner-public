import type { Route } from '@playwright/test'

// 只模拟顶栏的三个只读请求，其他路径和写操作仍由各页面的测试逐一检查。
export async function serveReadonlyHeader(route: Route): Promise<boolean> {
  const request = route.request()
  if (request.method() !== 'GET') return false
  let data: unknown
  switch (new URL(request.url()).pathname) {
    case '/api/v1/features':
      data = { esportsEnabled: false }
      break
    case '/api/v1/notifications/unread-count':
      data = 0
      break
    case '/api/v1/me/reminders':
      data = {
        version: 0,
        lastCheckedAt: null,
        nextCheckAt: null,
        due: false,
        deadline: false,
        matching: false,
        review: false,
      }
      break
    default:
      return false
  }
  await route.fulfill({ json: { data } })
  return true
}

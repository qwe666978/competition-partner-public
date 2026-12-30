import { readFile } from 'node:fs/promises'
import type { Browser, BrowserContext } from '@playwright/test'
const api = 'http://127.0.0.1:18080/api/v1'
const site = 'http://127.0.0.1:5173'
function cookieFrom(response: Response, fallback = '') {
  const cookie = response.headers.getSetCookie().find((value) => value.startsWith('CP_SESSION='))
  return cookie ? cookie.split(';')[0]! : fallback
}
// Persistent reviewer credentials stay outside browser traces, assertion messages and screenshots.
export async function localReviewer(browser: Browser, profile: 'default' | 'appeal' = 'default') {
  let reviewer: { email: string; password: string; userId: string }
  try {
    reviewer = JSON.parse(
      await readFile(
        new URL(
          profile === 'appeal'
            ? '../../../../.local/appeal-reviewer-account.json'
            : '../../../../.local/reviewer-account.json',
          import.meta.url,
        ),
        'utf8',
      ),
    )
    if (
      !reviewer ||
      typeof reviewer.email !== 'string' ||
      typeof reviewer.password !== 'string' ||
      typeof reviewer.userId !== 'string'
    )
      throw new Error('Invalid local credential file')
  } catch {
    throw new Error('本地审核员凭据缺失或格式不正确，请检查受限文件，不要输出内容。')
  }
  const csrfResponse = await fetch(`${api}/auth/csrf`)
  if (!csrfResponse.ok) throw new Error('审核员会话准备失败')
  const csrf = (await csrfResponse.json()).data as { token: string; headerName: string }
  const anonymous = cookieFrom(csrfResponse)
  const login = await fetch(`${api}/auth/login`, {
    method: 'POST',
    headers: {
      Cookie: anonymous,
      [csrf.headerName]: csrf.token,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({ email: reviewer.email, password: reviewer.password }),
  })
  if (!login.ok) throw new Error('审核员登录失败，请检查受限凭据，不要输出密码。')
  const account = (await login.json()).data as { id: string; roles: string[] }
  if (
    account.id !== reviewer.userId ||
    !account.roles.some((role) => ['MODERATOR', 'ADMIN'].includes(role))
  )
    throw new Error('审核员权限不符合预期')
  const cookie = cookieFrom(login, anonymous)
  if (!cookie.startsWith('CP_SESSION=')) throw new Error('审核员会话未建立')
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 } })
  await context.addCookies([
    {
      name: 'CP_SESSION',
      value: cookie.substring('CP_SESSION='.length),
      url: site,
      httpOnly: true,
      sameSite: 'Lax',
    },
  ])
  return { context, page: await context.newPage() }
}
export async function closeLocalReviewer(context: BrowserContext) {
  try {
    const response = await context.request.get(`${site}/api/v1/auth/csrf`)
    if (response.ok()) {
      const csrf = (await response.json()).data as { token: string; headerName: string }
      await context.request.post(`${site}/api/v1/auth/logout`, {
        headers: { [csrf.headerName]: csrf.token },
      })
    }
  } finally {
    await context.close()
  }
}

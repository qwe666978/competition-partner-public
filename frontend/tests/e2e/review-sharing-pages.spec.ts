import { test, expect, type BrowserContext, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import { write, freshMinute } from './helpers/experience-source'

test.use({ trace: 'off', actionTimeout: 20000 })
const confirmation = '我已核对对象、选择和展示范围，确认保存本次授权设置'
const choice = '允许向本团队该合作对象展示五维'
const scoreBody = {
  policyVersion: 'P10_V1',
  confirmed: true,
  scores: { completion: 1, communication: 2, punctuality: 3, collaboration: 4, responsibility: 5 },
  explanation: '<script>合成作者私有说明，不可给对方</script>',
}
async function user(context: BrowserContext, nickname: string) {
  const email = `window-pages-sharing-${randomUUID()}@example.test`,
    password = `Synthetic-${randomUUID()}`
  const r = await write(
    context,
    '/auth/register',
    { email, password, nickname, ageBand: 'ADULT' },
    'POST',
    201,
  )
  await write(context, '/auth/login', { email, password })
  return String(r.id)
}
function seed(a: string, b: string, team?: string) {
  const script = fileURLToPath(
    new URL(
      `../../../scripts/${team ? 'expire-review-sharing-window-pages' : 'seed-review-window-pages'}.ps1`,
      import.meta.url,
    ),
  )
  const args = [
    '-NoProfile',
    '-File',
    script,
    '-OwnerId',
    a,
    '-PartnerId',
    b,
    ...(team ? ['-TeamId', team] : ['-Mode', 'Ready']),
  ]
  const r = JSON.parse(
    execFileSync('pwsh', args, { encoding: 'utf8', windowsHide: true, timeout: 30000 }),
  )
  expect(r.synthetic).toBe(true)
  if (team) expect(r.expired).toBe(true)
  return String(r.teamId)
}
const own = (team: string, target: string) => `/account/teams/${team}/reviews/${target}`
const settings = (team: string, target: string) => own(team, target) + '/score-sharing'
const inbox = (team: string, author: string) => `/account/teams/${team}/received-reviews/${author}`
async function prepare(page: Page, team: string, target: string) {
  await page.goto(`/account/teams/${team}/cooperation-windows/${target}`)
  await page
    .getByRole('checkbox', {
      name: '我已核对团队与合作对象，确认按首次准备时的绑定来源固定窗口',
      exact: true,
    })
    .check()
  await page.getByRole('button', { name: '确认准备合作窗口', exact: true }).click()
  await expect(page.getByText(/准备回执已确认/)).toBeVisible()
}
async function save(page: Page, enabled: boolean) {
  await page.getByRole('checkbox', { name: choice, exact: true }).setChecked(enabled)
  await page.getByRole('checkbox', { name: confirmation, exact: true }).check()
  await page.getByRole('button', { name: '保存展示授权', exact: true }).click()
}
async function capture(page: Page, name: string) {
  for (const width of [1280, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/review-sharing-${name}-${width}.png`,
      fullPage: true,
    })
  }
}
async function expectHidden(page: Page) {
  await expect(page.getByRole('heading', { name: '未找到可访问的资料', exact: true })).toBeVisible()
  await expect(page.locator('.resume-content dd')).toHaveCount(0)
  await expect(page.getByText(scoreBody.explanation, { exact: true })).toHaveCount(0)
}
test('default off, explicit grant replay, mutual release and revocation with private text kept', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(240000)
  await freshMinute()
  const partner = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const a = await user(context, '合成授权作者'),
      b = await user(partner, '合成收到对象'),
      team = seed(a, b)
    await prepare(page, team, b)
    await write(context, `/me/teams/${team}/reviews/${b}`, scoreBody)
    await page.goto(own(team, b))
    await page.getByRole('link', { name: '管理五维展示授权', exact: true }).click()
    await expect(page.getByRole('heading', { name: '本次读取：未授权', exact: true })).toBeVisible()
    await expect(page.getByRole('checkbox', { name: choice, exact: true })).not.toBeChecked()
    await expect(page.getByRole('checkbox', { name: confirmation, exact: true })).not.toBeChecked()
    await capture(page, 'off')
    const p = await partner.newPage()
    await p.goto(inbox(team, a))
    await expectHidden(p)
    const calls: { key: string | undefined; body: unknown }[] = []
    await page.route(`**/api/v1/me/teams/${team}/reviews/${b}/score-sharing`, async (route) => {
      if (route.request().method() !== 'POST') return route.continue()
      calls.push({
        key: route.request().headers()['idempotency-key'],
        body: route.request().postDataJSON(),
      })
      const response = await route.fetch()
      expect(response.status()).toBe(200)
      if (calls.length === 1) return route.abort('failed')
      return route.fulfill({ response })
    })
    await save(page, true)
    await expect(page.getByRole('button', { name: '重试原请求', exact: true })).toBeVisible()
    await expect(page.getByRole('checkbox', { name: choice, exact: true })).toBeDisabled()
    await capture(page, 'unknown')
    await page.getByRole('button', { name: '重试原请求', exact: true }).click()
    await expect(page.getByText(/本次展示授权操作回执已确认/)).toBeVisible()
    expect(calls).toHaveLength(2)
    expect(calls[0].key).toBeTruthy()
    expect(calls[1]).toEqual(calls[0])
    await capture(page, 'receipt')
    await page.getByRole('button', { name: '重新读取当前设置', exact: true }).click()
    await expect(page.getByRole('heading', { name: '本次读取：已授权', exact: true })).toBeVisible()
    await capture(page, 'on')
    await p.getByRole('button', { name: '重新读取收到评价', exact: true }).click()
    await expectHidden(p)
    // Keep the real shared limit: one prepare, one score and two grant attempts this minute.
    await freshMinute()
    await write(partner, `/me/teams/${team}/reviews/${a}`, scoreBody)
    await p.getByRole('button', { name: '重新读取收到评价', exact: true }).click()
    await expect(p.getByRole('heading', { name: '该对象给本人的五维', exact: true })).toBeVisible()
    for (let i = 1; i <= 5; i++)
      await expect(p.locator('.resume-content dd').nth(i - 1)).toHaveText(`${i} 分`)
    await expect(p.getByText(scoreBody.explanation, { exact: true })).toHaveCount(0)
    await expect(p.locator('form')).toHaveCount(0)
    await capture(p, 'received')
    await save(page, false)
    await expect(page.getByText(/操作回执已确认/)).toBeVisible()
    await page.getByRole('button', { name: '重新读取当前设置', exact: true }).click()
    await expect(page.getByRole('heading', { name: '本次读取：未授权', exact: true })).toBeVisible()
    await p.getByRole('button', { name: '重新读取收到评价', exact: true }).click()
    await expectHidden(p)
    await capture(p, 'hidden')
    await page.goto(own(team, b))
    await expect(page.getByText(scoreBody.explanation, { exact: true })).toBeVisible()
    const outsider = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      await user(outsider, '合成无关接收账号')
      const q = await outsider.newPage()
      await q.goto(inbox(team, a))
      await expectHidden(q)
      await q.goto(settings(team, b))
      await expect(
        q.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
      ).toBeVisible()
    } finally {
      await outsider.close()
    }
    const guest = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      const q = await guest.newPage()
      await q.goto(inbox(team, a))
      await expect(q.getByRole('heading', { name: '登录后继续', exact: true })).toBeVisible()
    } finally {
      await guest.close()
    }
  } finally {
    await partner.close()
  }
})
test('single-sided fixed close releases authorized scores and stale settings conflict', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const partner = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const a = await user(context, '合成截止作者'),
      b = await user(partner, '合成截止接收者'),
      team = seed(a, b)
    await prepare(page, team, b)
    await write(context, `/me/teams/${team}/reviews/${b}`, scoreBody)
    seed(a, b, team) // Restricted historical-fixture change, never a real-user application operation.
    await page.goto(settings(team, b))
    await save(page, true)
    await expect(page.getByText(/操作回执已确认/)).toBeVisible()
    await page.getByRole('button', { name: '重新读取当前设置', exact: true }).click()
    await expect(page.getByRole('heading', { name: '本次读取：已授权', exact: true })).toBeVisible()
    const p = await partner.newPage()
    await p.goto(inbox(team, a))
    await expect(p.getByRole('heading', { name: '该对象给本人的五维', exact: true })).toBeVisible()
    await capture(p, 'expired')
    const ownMissing = await partner.request.get(`/api/v1/me/teams/${team}/reviews/${a}`)
    expect(ownMissing.status()).toBe(404)
    await page.getByRole('checkbox', { name: choice, exact: true }).uncheck()
    await page.getByRole('checkbox', { name: confirmation, exact: true }).check()
    await write(context, `/me/teams/${team}/reviews/${b}/score-sharing`, {
      policyVersion: 'RECIPIENT_SCORES_V1',
      expectedVersion: 1,
      allowScores: false,
      confirmed: true,
    })
    const response = page.waitForResponse(
      (r) => r.request().method() === 'POST' && r.url().endsWith('/score-sharing'),
    )
    await page.getByRole('button', { name: '保存展示授权', exact: true }).click()
    expect((await response).status()).toBe(409)
    await expect(page.getByRole('checkbox', { name: choice, exact: true })).not.toBeChecked()
    await expect(page.getByRole('button', { name: '保存展示授权', exact: true })).toBeDisabled()
    await capture(page, 'conflict')
    await page.getByRole('button', { name: '重新读取当前设置', exact: true }).click()
    await page.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
    await expect(page.getByRole('heading', { name: '本次读取：未授权', exact: true })).toBeVisible()
    await p.getByRole('button', { name: '重新读取收到评价', exact: true }).click()
    await expectHidden(p)
  } finally {
    await partner.close()
  }
})

import { test, expect, type BrowserContext, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import { write, freshMinute } from './helpers/experience-source'

test.use({ trace: 'off', actionTimeout: 20000 })
const confirmation = '我已核对团队与合作对象，确认按首次准备时的绑定来源固定窗口'
async function user(context: BrowserContext, nickname: string) {
  const email = `window-pages-${randomUUID()}@example.test`,
    password = `Synthetic-${randomUUID()}`
  const registered = await write(
    context,
    '/auth/register',
    { email, password, nickname, ageBand: 'ADULT' },
    'POST',
    201,
  )
  await write(context, '/auth/login', { email, password })
  return String(registered.id)
}
function seed(owner: string, partner: string, mode: string) {
  // Explicitly synthetic historical facts: UI cannot honestly wait seven days to create these states.
  const script = fileURLToPath(
    new URL('../../../scripts/seed-review-window-pages.ps1', import.meta.url),
  )
  const result = JSON.parse(
    execFileSync(
      'pwsh',
      ['-NoProfile', '-File', script, '-OwnerId', owner, '-PartnerId', partner, '-Mode', mode],
      { encoding: 'utf8', windowsHide: true, timeout: 30000 },
    ),
  )
  expect(result.synthetic).toBe(true)
  return String(result.teamId)
}
async function capture(page: Page, name: string) {
  for (const width of [1280, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/review-window-${name}-${width}.png`,
      fullPage: true,
    })
  }
}
async function prepare(page: Page) {
  await page.getByRole('checkbox', { name: confirmation, exact: true }).check()
  await page.getByRole('button', { name: '确认准备合作窗口', exact: true }).click()
  await expect(page.getByText(/准备回执已确认/)).toBeVisible()
  await page.getByRole('button', { name: '重新读取合作窗口', exact: true }).click()
}
test('roster entry, explicit preparation, exact lost-response retry and other-member read', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const partner = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const ownerId = await user(context, '合成窗口队长'),
      partnerId = await user(partner, '合成窗口队友')
    const team = seed(ownerId, partnerId, 'Ready')
    await page.goto(`/account/teams/${team}/members`)
    await page.getByRole('link', { name: '查看与合成窗口队友的合作窗口', exact: true }).click()
    await expect(page.getByRole('heading', { name: '尚未准备合作窗口', exact: true })).toBeVisible()
    await expect(page.getByText(/当前符合窗口准备条件/)).toBeVisible()
    await expect(page.getByRole('checkbox', { name: confirmation, exact: true })).not.toBeChecked()
    await expect(page.getByRole('button', { name: '确认准备合作窗口', exact: true })).toBeDisabled()
    await capture(page, 'unprepared')
    const attempts: { key: string | undefined; body: unknown }[] = []
    await page.route(
      `**/api/v1/me/teams/${team}/cooperation-windows/${partnerId}`,
      async (route) => {
        if (route.request().method() !== 'POST') return route.continue()
        const response = await route.fetch()
        expect(response.status()).toBe(200)
        attempts.push({
          key: route.request().headers()['idempotency-key'],
          body: route.request().postDataJSON(),
        })
        if (attempts.length === 1) return route.abort('failed')
        return route.fulfill({ response })
      },
    )
    await page.getByRole('checkbox', { name: confirmation, exact: true }).check()
    await page.getByRole('button', { name: '确认准备合作窗口', exact: true }).click()
    await expect(page.getByText(/结果尚未确认/)).toBeVisible()
    await page.getByRole('button', { name: '重试原请求', exact: true }).click()
    await expect(page.getByText(/准备回执已确认/)).toBeVisible()
    expect(attempts).toHaveLength(2)
    expect(attempts[1]).toEqual(attempts[0])
    expect(attempts[0]!.body).toEqual({ policyVersion: 'P10_V1', confirmed: true })
    await page.unrouteAll({ behavior: 'wait' })
    await page.getByRole('button', { name: '重新读取合作窗口', exact: true }).click()
    await expect(
      page.getByRole('heading', { name: '合作日期窗口已开放', exact: true }),
    ).toBeVisible()
    await capture(page, 'open')
    await expect(page.getByRole('button', { name: '确认准备合作窗口', exact: true })).toHaveCount(0)
    await expect(page.getByText(/窗口开放不代表已获得评分资格/)).toBeVisible()
    await expect(page.getByRole('link', { name: '查看本人评分资格', exact: true })).toHaveAttribute(
      'href',
      `/account/teams/${team}/reviews/${partnerId}/eligibility`,
    )
    await expect(page.getByRole('button', { name: '确认提交私有评价' })).toHaveCount(0)
    const other = await partner.newPage()
    await other.goto(`/account/teams/${team}/cooperation-windows/${ownerId}`)
    await expect(
      other.getByRole('heading', { name: '合作日期窗口已开放', exact: true }),
    ).toBeVisible()
    const guest = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      const p = await guest.newPage()
      await p.goto(page.url())
      await expect(p.getByRole('heading', { name: '登录后继续', exact: true })).toBeVisible()
    } finally {
      await guest.close()
    }
  } finally {
    await partner.close()
  }
})
test('cooling and expired windows remain separate states with no scoring action', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  const partner = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const a = await user(context, '合成窗口队长'),
      b = await user(partner, '合成窗口队友')
    for (const [mode, label, name] of [
      ['Cooling', '合作窗口仍在冷静期', 'cooling'],
      ['Expired', '合作日期窗口已结束', 'expired'],
    ] as const) {
      const team = seed(a, b, mode)
      await page.goto(`/account/teams/${team}/cooperation-windows/${b}`)
      await expect(
        page.getByRole('heading', { name: '尚未准备合作窗口', exact: true }),
      ).toBeVisible()
      await prepare(page)
      await expect(page.getByRole('heading', { name: label, exact: true })).toBeVisible()
      await capture(page, name)
      await expect(page.locator('form')).toHaveCount(0)
    }
  } finally {
    await partner.close()
  }
})
test('preparation hints block invalid facts and stale hints cannot bypass server rejection', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const partner = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const a = await user(context, '合成窗口队长'),
      b = await user(partner, '合成窗口队友')
    let selected = ''
    for (const [mode, message] of [
      ['Insufficient', '共同合作时长尚未达到要求'],
      ['Ongoing', '合作尚未有效终止'],
    ] as const) {
      const team = seed(a, b, mode)
      selected = `/account/teams/${team}/cooperation-windows/${b}`
      await page.goto(selected)
      await expect(page.getByText(new RegExp(message))).toBeVisible()
      await expect(page.getByRole('checkbox', { name: confirmation, exact: true })).toBeDisabled()
      await expect(
        page.getByRole('button', { name: '确认准备合作窗口', exact: true }),
      ).toBeDisabled()
      if (mode === 'Insufficient') await capture(page, 'rejected')
      // Replace only the read hint to emulate an out-of-date client. POST still hits real MySQL.
      const check = `**/api/v1/me/teams/${team}/cooperation-windows/${b}/preparation-check`
      await page.route(check, async (route) => {
        const response = await route.fetch()
        expect(response.status()).toBe(200)
        const json = await response.json()
        expect(json.data.state).not.toBe('READY_TO_PREPARE')
        await route.fulfill({
          response,
          json: { ...json, data: { state: 'READY_TO_PREPARE', policyVersion: 'P10_V1' } },
        })
      })
      await page.getByRole('button', { name: '重新读取合作窗口', exact: true }).click()
      await expect(page.getByText(/当前符合窗口准备条件/)).toBeVisible()
      await page.getByRole('checkbox', { name: confirmation, exact: true }).check()
      await page.getByRole('button', { name: '确认准备合作窗口', exact: true }).click()
      await expect(page.getByText(new RegExp(message))).toBeVisible()
      await expect(
        page.getByRole('button', { name: '确认准备合作窗口', exact: true }),
      ).toBeDisabled()
      await page.unroute(check)
    }
    const outsider = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      await user(outsider, '合成无关用户')
      const p = await outsider.newPage()
      await p.goto(selected)
      await expect(
        p.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
      ).toBeVisible()
      await expect(p.locator('form')).toHaveCount(0)
      await capture(p, 'denied')
    } finally {
      await outsider.close()
    }
  } finally {
    await partner.close()
  }
})

test('preparation read failure hides the form, retry recovers without a write', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const partner = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const a = await user(context, '合成检查本人'),
      b = await user(partner, '合成检查对象')
    const team = seed(a, b, 'Ready')
    const path = `**/api/v1/me/teams/${team}/cooperation-windows/${b}/preparation-check`
    let failed = false
    const writes: string[] = []
    page.on('request', (r) => {
      if (r.method() === 'POST' && r.url().includes('/cooperation-windows/')) writes.push(r.url())
    })
    await page.route(path, async (route) => {
      const response = await route.fetch()
      expect(response.status()).toBe(200)
      if (!failed) {
        failed = true
        await route.fulfill({
          status: 503,
          json: { code: 'SYNTHETIC_READ_FAILURE', message: '合成准备检查读取失败' },
        })
      } else await route.fulfill({ response })
    })
    await page.goto(`/account/teams/${team}/cooperation-windows/${b}`)
    await expect(page.getByRole('heading', { name: '暂时无法读取资料', exact: true })).toBeVisible()
    await expect(page.locator('form')).toHaveCount(0)
    await capture(page, 'check-failed')
    await page.getByRole('button', { name: '重新加载', exact: true }).click()
    await expect(page.getByText(/当前符合窗口准备条件/)).toBeVisible()
    await expect(page.getByRole('checkbox', { name: confirmation, exact: true })).not.toBeChecked()
    expect(writes).toEqual([])
  } finally {
    await partner.close()
  }
})

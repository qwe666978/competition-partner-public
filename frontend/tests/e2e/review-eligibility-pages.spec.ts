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
      path: `output/playwright/review-eligibility-${name}-${width}.png`,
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
function seedReview(owner: string, partner: string, team: string, reverse = false) {
  const script = fileURLToPath(
    new URL('../../../scripts/seed-review-eligibility-pages.ps1', import.meta.url),
  )
  const args = [
    '-NoProfile',
    '-File',
    script,
    '-OwnerId',
    owner,
    '-PartnerId',
    partner,
    '-TeamId',
    team,
  ]
  if (reverse) args.push('-Reverse')
  expect(
    JSON.parse(execFileSync('pwsh', args, { encoding: 'utf8', windowsHide: true, timeout: 30000 }))
      .synthetic,
  ).toBe(true)
}
test('window entry, unprepared/open/own-reviewed states and reverse direction privacy', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const partner = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const a = await user(context, '合成资格本人'),
      b = await user(partner, '合成资格对象'),
      team = seed(a, b, 'Ready')
    await page.goto(`/account/teams/${team}/cooperation-windows/${b}`)
    await page.getByRole('link', { name: '查看本人评分资格', exact: true }).click()
    await expect(
      page.getByRole('heading', { name: '需要先准备合作窗口', exact: true }),
    ).toBeVisible()
    await capture(page, 'unprepared')
    await page.getByRole('link', { name: '返回合作窗口', exact: true }).click()
    await prepare(page)
    await page.getByRole('link', { name: '查看本人评分资格', exact: true }).click()
    await expect(
      page.getByRole('heading', { name: '本次查询满足P10规则', exact: true }),
    ).toBeVisible()
    await capture(page, 'eligible')
    seedReview(a, b, team, true)
    await page.getByRole('button', { name: '重新读取评分资格', exact: true }).click()
    await expect(
      page.getByRole('heading', { name: '本次查询满足P10规则', exact: true }),
    ).toBeVisible()
    seedReview(a, b, team)
    await page.getByRole('button', { name: '重新读取评分资格', exact: true }).click()
    await expect(
      page.getByRole('heading', { name: '本人在本团队已评价该对象', exact: true }),
    ).toBeVisible()
    await capture(page, 'reviewed')
    await expect(page.locator('form')).toHaveCount(0)
    await expect(page.getByText(/不展示对方评价或提交情况/)).toBeVisible()
    const outsider = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      await user(outsider, '合成无关账号')
      const p = await outsider.newPage()
      await p.goto(page.url())
      await expect(
        p.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
      ).toBeVisible()
      await capture(p, 'denied')
    } finally {
      await outsider.close()
    }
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
test('cooling and expired are read-only server states', async ({ page, context, browser }) => {
  test.setTimeout(180000)
  await freshMinute()
  const partner = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const a = await user(context, '合成日期本人'),
      b = await user(partner, '合成日期对象')
    for (const [mode, label, name] of [
      ['Cooling', '仍在冷静期', 'cooling'],
      ['Expired', '评分日期窗口已结束', 'expired'],
    ] as const) {
      const team = seed(a, b, mode)
      await page.goto(`/account/teams/${team}/cooperation-windows/${b}`)
      await prepare(page)
      await page.getByRole('link', { name: '查看本人评分资格', exact: true }).click()
      await expect(page.getByRole('heading', { name: label, exact: true })).toBeVisible()
      await expect(page.locator('form')).toHaveCount(0)
      await capture(page, name)
    }
  } finally {
    await partner.close()
  }
})

import { test, expect, type BrowserContext, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import { write, freshMinute } from './helpers/experience-source'

test.use({ trace: 'off', actionTimeout: 20000 })
const confirmation = '我已核对五维与对象，确认提交后不能普通编辑或撤回'
const labels = ['工作完成度', '沟通能力', '时间观念', '团队协作', '责任心']
async function user(context: BrowserContext, nickname: string) {
  const email = `window-pages-private-review-${randomUUID()}@example.test`,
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
function seed(owner: string, partner: string) {
  // Synthetic historical overlap only; requests, scores, sessions and MySQL persistence are real.
  const script = fileURLToPath(
    new URL('../../../scripts/seed-review-window-pages.ps1', import.meta.url),
  )
  const r = JSON.parse(
    execFileSync(
      'pwsh',
      ['-NoProfile', '-File', script, '-OwnerId', owner, '-PartnerId', partner, '-Mode', 'Ready'],
      { encoding: 'utf8', windowsHide: true, timeout: 30000 },
    ),
  )
  expect(r.synthetic).toBe(true)
  return String(r.teamId)
}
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
  await page.getByRole('link', { name: '查看本人评分资格', exact: true }).click()
  await page.getByRole('link', { name: '填写私有评价', exact: true }).click()
  await expect(page.getByRole('heading', { name: '填写私有评价', exact: true })).toBeVisible()
}
async function fill(page: Page, explanation: string) {
  for (const [i, label] of labels.entries())
    await page.getByRole('combobox', { name: label, exact: true }).selectOption(String(i + 1))
  await page.getByRole('textbox', { name: '事实说明', exact: true }).fill(explanation)
  await page.getByRole('checkbox', { name: confirmation, exact: true }).check()
}
async function capture(page: Page, name: string) {
  for (const width of [1280, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/private-review-${name}-${width}.png`,
      fullPage: true,
    })
  }
}
test('real private submit, lost response replay, own view and direction privacy', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const partner = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const a = await user(context, '合成评分本人'),
      b = await user(partner, '合成评分对象'),
      team = seed(a, b)
    await prepare(page, team, b)
    for (const label of labels)
      await expect(page.getByRole('combobox', { name: label, exact: true })).toHaveValue('')
    await expect(page.getByRole('checkbox', { name: confirmation, exact: true })).not.toBeChecked()
    await expect(page.getByRole('button', { name: '确认提交私有评价', exact: true })).toBeDisabled()
    await capture(page, 'empty')
    const explanation = '<script>合成私有事实，仅本人可见</script>'
    await fill(page, explanation)
    const calls: { key: string | undefined; body: unknown }[] = []
    await page.route(`**/api/v1/me/teams/${team}/reviews/${b}`, async (route) => {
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
    await page.getByRole('button', { name: '确认提交私有评价', exact: true }).click()
    await expect(page.getByRole('button', { name: '重试原请求', exact: true })).toBeVisible()
    await expect(page.getByRole('combobox', { name: labels[0], exact: true })).toBeDisabled()
    await capture(page, 'unknown')
    await page.getByRole('button', { name: '重试原请求', exact: true }).click()
    await expect(page.getByText(/提交回执已确认/)).toBeVisible()
    expect(calls).toHaveLength(2)
    expect(calls[0].key).toBeTruthy()
    expect(calls[1]).toEqual(calls[0])
    await capture(page, 'receipt')
    await page.getByRole('button', { name: '读取本人已保存评价', exact: true }).click()
    await expect(page.getByRole('heading', { name: '本人已保存的评价', exact: true })).toBeVisible()
    await expect(page.getByText(explanation, { exact: true })).toBeVisible()
    expect(await page.locator('.resume-content script').count()).toBe(0)
    await expect(page.locator('form')).toHaveCount(0)
    for (let i = 1; i <= 5; i++)
      await expect(page.locator('.resume-content dd').nth(i - 1)).toHaveText(`${i} 分`)
    await capture(page, 'saved')
    const p = await partner.newPage()
    await p.goto(`/account/teams/${team}/reviews/${a}`)
    await expect(p.getByRole('heading', { name: '填写私有评价', exact: true })).toBeVisible()
    await expect(p.getByText(explanation, { exact: true })).toHaveCount(0)
    const outsider = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      await user(outsider, '合成无关评分账号')
      const denied = await outsider.newPage()
      await denied.goto(page.url())
      await expect(
        denied.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
      ).toBeVisible()
      await expect(denied.getByText(explanation, { exact: true })).toHaveCount(0)
      await capture(denied, 'denied')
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
test('explicit discard clears form; real duplicate conflict retains input until reread', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const partner = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const a = await user(context, '合成冲突本人'),
      b = await user(partner, '合成冲突对象'),
      team = seed(a, b)
    await prepare(page, team, b)
    await page.getByRole('combobox', { name: labels[0], exact: true }).selectOption('2')
    await page.getByRole('button', { name: '读取本人已保存评价', exact: true }).click()
    await page.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
    await expect(page.getByRole('combobox', { name: labels[0], exact: true })).toHaveValue('')
    await fill(page, '本页未保存的合成说明')
    await write(context, `/me/teams/${team}/reviews/${b}`, {
      policyVersion: 'P10_V1',
      confirmed: true,
      scores: {
        completion: 5,
        communication: 5,
        punctuality: 5,
        collaboration: 5,
        responsibility: 5,
      },
      explanation: '模拟同一本人另一标签页的真实提交',
    })
    const result = page.waitForResponse(
      (r) => r.request().method() === 'POST' && r.url().endsWith(`/reviews/${b}`),
    )
    await page.getByRole('button', { name: '确认提交私有评价', exact: true }).click()
    expect((await result).status()).toBe(409)
    await expect(page.getByRole('textbox', { name: '事实说明', exact: true })).toHaveValue(
      '本页未保存的合成说明',
    )
    await expect(page.getByRole('button', { name: '确认提交私有评价', exact: true })).toBeDisabled()
    await capture(page, 'conflict')
    await page.getByRole('button', { name: '读取本人已保存评价', exact: true }).click()
    await page.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
    await expect(page.getByText('模拟同一本人另一标签页的真实提交', { exact: true })).toBeVisible()
    await expect(page.locator('form')).toHaveCount(0)
  } finally {
    await partner.close()
  }
})

import { test, expect, type BrowserContext, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import { write, freshMinute } from './helpers/experience-source'

test.use({ trace: 'off', actionTimeout: 20000 })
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
function seed(
  owner: string,
  partner: string,
  mode: 'Historical' | 'NoOverlap',
): { teamId: string; membershipId: string } {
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
  return result
}
async function capture(page: Page, name: string) {
  for (const width of [1280, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/cooperation-partners-${name}-${width}.png`,
      fullPage: true,
    })
  }
}

test('departed member follows private history entry, pages and prepares a window; unrelated account denied', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const partner = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const ownerId = await user(context, '合成历史本人'),
      partnerId = await user(partner, '合成私有队友昵称')
    const { teamId, membershipId } = seed(ownerId, partnerId, 'Historical')
    await page.goto(`/account/team-memberships/${membershipId}`)
    await expect(page.getByRole('link', { name: '查看队内成员', exact: true })).toHaveCount(0)
    await page.getByRole('link', { name: '查看当前及历史合作对象', exact: true }).click()
    await expect(
      page.getByRole('heading', { name: '合作对象 · 共 1 人', exact: true }),
    ).toBeVisible()
    await expect(page.getByText(`合作对象 #${partnerId}`, { exact: true })).toBeVisible()
    await expect(page.getByText(/不代表已满168小时/)).toBeVisible()
    await expect(page.getByText('合成私有队友昵称', { exact: true })).toHaveCount(0)
    await expect(page.getByText('OTHER: 合成历史测试', { exact: true })).toHaveCount(0)
    await expect(page.locator('form')).toHaveCount(0)
    await capture(page, 'list')
    // A later page is empty even though total remains one; URL/reload/back uses real API.
    await page.goto(`/account/teams/${teamId}/cooperation-partners?page=2`)
    await expect(page.getByText(/当前页没有可展示/)).toBeVisible()
    await expect(page.getByText('第 2 页 · 共 1 人', { exact: true })).toBeVisible()
    await page.getByRole('button', { name: '上一页', exact: true }).click()
    await expect(
      page.getByRole('link', { name: `查看对象${partnerId}的合作窗口`, exact: true }),
    ).toBeVisible()
    await page.getByRole('link', { name: `查看对象${partnerId}的合作窗口`, exact: true }).click()
    await expect(page.getByRole('heading', { name: '尚未准备合作窗口', exact: true })).toBeVisible()
    await page
      .getByRole('checkbox', {
        name: '我已核对团队与合作对象，确认按首次准备时的绑定来源固定窗口',
        exact: true,
      })
      .check()
    await page.getByRole('button', { name: '确认准备合作窗口', exact: true }).click()
    await expect(page.getByText(/准备回执已确认/)).toBeVisible()
    await page.getByRole('button', { name: '重新读取合作窗口', exact: true }).click()
    await expect(
      page.getByRole('heading', { name: '合作日期窗口已开放', exact: true }),
    ).toBeVisible()
    await page.getByRole('link', { name: '返回合作对象', exact: true }).click()
    await expect(page.getByText(`合作对象 #${partnerId}`, { exact: true })).toBeVisible()
    const outsider = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      await user(outsider, '合成无关用户')
      const denied = await outsider.newPage()
      await denied.goto(`/account/teams/${teamId}/cooperation-partners`)
      await expect(
        denied.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
      ).toBeVisible()
      await expect(denied.getByRole('link', { name: /查看对象/ })).toHaveCount(0)
      await capture(denied, 'denied')
    } finally {
      await outsider.close()
    }
  } finally {
    await partner.close()
  }
})

test('no positive overlap is empty; guest sees login and read never prepares a window', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(90000)
  const partner = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const ownerId = await user(context, '合成无交集本人'),
      partnerId = await user(partner, '合成后续成员')
    const { teamId, membershipId } = seed(ownerId, partnerId, 'NoOverlap')
    const writes: string[] = []
    page.on('request', (request) => {
      if (request.method() === 'POST' && request.url().includes('/cooperation-windows/'))
        writes.push(request.url())
    })
    await page.goto(`/account/team-memberships/${membershipId}`)
    await page.getByRole('link', { name: '查看当前及历史合作对象', exact: true }).click()
    await expect(
      page.getByRole('heading', { name: '合作对象 · 共 0 人', exact: true }),
    ).toBeVisible()
    await expect(page.getByText(/当前页没有可展示/)).toBeVisible()
    await expect(page.getByRole('link', { name: /查看对象/ })).toHaveCount(0)
    await page.getByRole('button', { name: '重新读取合作对象', exact: true }).click()
    await expect(
      page.getByRole('heading', { name: '合作对象 · 共 0 人', exact: true }),
    ).toBeVisible()
    expect(writes).toEqual([])
    await capture(page, 'empty')
    const guest = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      const p = await guest.newPage()
      await p.goto(`/account/teams/${teamId}/cooperation-partners`)
      await expect(p.getByRole('heading', { name: '登录后继续', exact: true })).toBeVisible()
      await expect(p.getByRole('link', { name: /查看对象/ })).toHaveCount(0)
    } finally {
      await guest.close()
    }
  } finally {
    await partner.close()
  }
})

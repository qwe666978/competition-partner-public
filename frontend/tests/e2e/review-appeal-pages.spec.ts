import { test, expect, type Page } from '@playwright/test'
import {
  base,
  reason,
  write,
  user,
  seed,
  prepare,
  cleanup,
  nextMinute,
  credentials,
  capture as capturePage,
} from './helpers/review-appeal'
import { randomUUID } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
const confirmation = '我已核对团队、评价作者和理由，确认提交后不能普通编辑或撤回'
test.afterEach(() => credentials.clear())
const capture = (page: Page, state: string) => capturePage(page, state, 'review-appeal')
test('real submit, lost successful response replay, private own query and author revocation', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(210000)
  await nextMinute()
  let fixture: { a: string; b: string; team: string } | undefined
  const author = await browser.newContext({ baseURL: base })
  try {
    const a = await user(author),
      b = await user(context),
      team = seed(a, b)
    fixture = { a, b, team }
    await prepare(author, context, team, a, b)
    const path = `/account/teams/${team}/received-reviews/${a}/appeal`
    await page.goto(path)
    await expect(page.getByText('尚无首次展示记录。', { exact: false })).toBeVisible()
    await expect(page.locator('textarea')).toHaveCount(0)
    await capture(page, 'not-recorded')
    await page.getByRole('link', { name: '返回收到的五维评价', exact: true }).click()
    await expect(
      page.getByRole('heading', { name: '该对象给本人的五维', exact: true }),
    ).toBeVisible()
    await page.getByRole('link', { name: '查看本人申诉日期与记录', exact: true }).click()
    await expect(page.getByRole('heading', { name: '填写私有申诉', exact: true })).toBeVisible()
    await capture(page, 'open')
    // Five setup writes use the real default shared rate budget; wait instead of raising it.
    await write(author, `/me/teams/${team}/reviews/${b}/score-sharing`, {
      policyVersion: 'RECIPIENT_SCORES_V1',
      expectedVersion: 1,
      allowScores: false,
      confirmed: true,
    })
    await nextMinute()
    const attempts: { key: string | null; body: string | null }[] = []
    await page.route(`**/api/v1/me/teams/${team}/received-reviews/${a}/appeal`, async (route) => {
      if (route.request().method() !== 'POST') return route.continue()
      attempts.push({
        key: route.request().headers()['idempotency-key'] ?? null,
        body: route.request().postData(),
      })
      const response = await route.fetch()
      expect(response.status()).toBe(200)
      if (attempts.length === 1) await route.abort('connectionfailed')
      else await route.fulfill({ response })
    })
    await page.getByRole('textbox', { name: '申诉理由', exact: true }).fill(reason)
    await page.getByRole('checkbox', { name: confirmation, exact: true }).check()
    await page.getByRole('button', { name: '确认提交私有申诉', exact: true }).click()
    await expect(page.getByText(/结果尚未确认/)).toBeVisible()
    await expect(page.getByRole('textbox', { name: '申诉理由', exact: true })).toBeDisabled()
    await capture(page, 'unknown')
    await page.getByRole('button', { name: '重试原请求', exact: true }).click()
    await expect(page.getByText(/申诉提交回执已确认/)).toBeVisible()
    expect(attempts).toHaveLength(2)
    expect(attempts[1]).toEqual(attempts[0])
    await capture(page, 'receipt')
    await page.getByRole('button', { name: '重新读取申诉资料', exact: true }).click()
    await expect(page.getByRole('heading', { name: '本人已保存的申诉', exact: true })).toBeVisible()
    await expect(page.getByText(reason, { exact: true })).toBeVisible()
    expect(await page.evaluate(() => document.querySelector('.team-text script') === null)).toBe(
      true,
    )
    await expect(page.locator('textarea')).toHaveCount(0)
    await capture(page, 'saved')
    const hidden = await author.request.get(
      base + `/api/v1/me/teams/${team}/received-reviews/${b}/appeal`,
    )
    expect(hidden.status()).toBe(404)
    expect(await hidden.text()).not.toContain(reason)
    const denied = await browser.newPage({ baseURL: base })
    try {
      await denied.goto(path)
      await expect(denied.getByRole('heading', { name: '登录后继续', exact: true })).toBeVisible()
      await capture(denied, 'guest')
    } finally {
      await denied.close()
    }
  } finally {
    await author.close()
    if (fixture) cleanup(fixture.a, fixture.b, fixture.team)
  }
})
test('real overdue window hides submission and forged post is rejected', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(120000)
  await nextMinute()
  let fixture: { a: string; b: string; team: string } | undefined
  const author = await browser.newContext({ baseURL: base })
  try {
    const a = await user(author),
      b = await user(context),
      team = seed(a, b)
    fixture = { a, b, team }
    await prepare(author, context, team, a, b)
    expect(
      (await context.request.get(base + `/api/v1/me/teams/${team}/received-reviews/${a}`)).status(),
    ).toBe(200)
    const script = fileURLToPath(
      new URL('../../../scripts/expire-review-appeal-pages.ps1', import.meta.url),
    )
    const expired = JSON.parse(
      execFileSync(
        'pwsh',
        ['-NoProfile', '-File', script, '-OwnerId', a, '-PartnerId', b, '-TeamId', team],
        { encoding: 'utf8', windowsHide: true, timeout: 30000 },
      ),
    )
    expect(expired.synthetic).toBe(true)
    await page.goto(`/account/teams/${team}/received-reviews/${a}/appeal`)
    await expect(page.getByText(/申诉期已截止/)).toBeVisible()
    await expect(page.locator('textarea')).toHaveCount(0)
    await capture(page, 'closed')
    await nextMinute()
    const csrf = (await (await context.request.get(base + '/api/v1/auth/csrf')).json()).data
    const response = await context.request.post(
      base + `/api/v1/me/teams/${team}/received-reviews/${a}/appeal`,
      {
        data: { policyVersion: 'REVIEW_APPEAL_SUBMIT_V1', confirmed: true, reason: '合成过期拒绝' },
        headers: { [csrf.headerName]: csrf.token, 'Idempotency-Key': randomUUID() },
      },
    )
    expect(response.status()).toBe(409)
    expect((await response.json()).code).toBe('APPEAL_WINDOW_CLOSED')
  } finally {
    await author.close()
    if (fixture) cleanup(fixture.a, fixture.b, fixture.team)
  }
})

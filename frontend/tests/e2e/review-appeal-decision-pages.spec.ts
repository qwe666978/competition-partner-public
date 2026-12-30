import { test, expect, type Page, type BrowserContext } from '@playwright/test'
import {
  base,
  reason,
  write,
  staff,
  submitted,
  cleanup,
  nextMinute,
  credentials,
  capture as capturePage,
} from './helpers/review-appeal'
const confirmation = '我已核对申诉对象、审核范围和选择，确认保存本次审核授权'
const capture = (page: Page, state: string) => capturePage(page, state, 'review-appeal-decision')
async function saveAuthorization(page: Page, enabled: boolean) {
  await page
    .getByRole('checkbox', { name: '允许指定独立审核员处理本份申诉', exact: true })
    .setChecked(enabled)
  await page.getByRole('checkbox', { name: confirmation, exact: true }).check()
  await page.getByRole('button', { name: '保存审核授权', exact: true }).click()
  await expect(page.getByText(/审核授权操作回执已确认/)).toBeVisible()
  await page.getByRole('button', { name: '重新读取当前设置', exact: true }).click()
  await expect(
    page.getByRole('heading', {
      name: enabled ? '本次读取：已授权' : '本次读取：未授权',
      exact: true,
    }),
  ).toBeVisible()
}
const decisionConfirmation = '我已核对结果及双方可见说明，确认结案不可普通改写且停止审核正文访问'
const sharedNote = '<script>合成双方处理说明（非真实结论）</script>\n 请勿包含私有资料 '
async function grantAndClaim(
  page: Page,
  reviewer: BrowserContext,
  f: Awaited<ReturnType<typeof submitted>>,
) {
  await page.goto(f.own)
  await saveAuthorization(page, true)
  await write(reviewer, '/admin/review-appeal-tasks/' + f.id + '/claim', {
    policyVersion: 'REVIEW_APPEAL_ACCESS_V1',
    confirmed: true,
  })
}
async function fillDecision(page: Page, outcome: string) {
  await page.getByLabel('结案结果', { exact: true }).selectOption(outcome)
  await page.getByLabel('双方可见的处理说明', { exact: true }).fill(sharedNote)
  await page.getByRole('checkbox', { name: decisionConfirmation, exact: true }).check()
}
test('real hide decision lost response recovery, both parties and closed access', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(300000)
  const a = await browser.newContext({ baseURL: base }),
    reviewer = await browser.newContext({ baseURL: base })
  let f: Awaited<ReturnType<typeof submitted>> | undefined
  try {
    await nextMinute()
    f = await submitted(a, context)
    await staff(reviewer, 'MODERATOR')
    await nextMinute()
    await grantAndClaim(page, reviewer, f)
    const rp = await reviewer.newPage()
    let detailReads = 0
    rp.on('request', (r) => {
      if (r.url().endsWith('/api/v1/admin/review-appeal-tasks/' + f!.id) && r.method() === 'GET')
        detailReads++
    })
    await rp.goto('/admin/review-appeal-tasks/' + f.id)
    await rp.getByRole('link', { name: '填写结案结果', exact: true }).click()
    await expect(rp.getByRole('heading', { name: '提交申诉结案', exact: true })).toBeVisible()
    await expect(rp.getByLabel('双方可见的处理说明', { exact: true })).toHaveValue('')
    expect(await rp.locator('body').innerText()).not.toContain(reason)
    await capture(rp, 'form')
    const attempts: { key: string | undefined; body: string | null }[] = []
    await rp.route('**/api/v1/admin/review-appeal-tasks/' + f.id + '/decision', async (route) => {
      attempts.push({
        key: route.request().headers()['idempotency-key'],
        body: route.request().postData(),
      })
      const response = await route.fetch()
      expect(response.status()).toBe(200)
      if (attempts.length === 1) await route.abort('connectionfailed')
      else await route.fulfill({ response })
    })
    await fillDecision(rp, 'HIDE_RECEIVED')
    const readsBefore = detailReads
    await rp.getByRole('button', { name: '确认提交结案', exact: true }).click()
    await expect(rp.getByText(/结果尚未确认/)).toBeVisible()
    await expect(rp.getByLabel('双方可见的处理说明', { exact: true })).toBeDisabled()
    await capture(rp, 'unknown')
    await rp.getByRole('button', { name: '重试原请求', exact: true }).click()
    await expect(rp.getByText(/结案回执已确认/)).toBeVisible()
    expect(attempts).toHaveLength(2)
    expect(attempts[1]).toEqual(attempts[0])
    expect(detailReads).toBe(readsBefore)
    await expect(rp.locator('form')).toHaveCount(0)
    await capture(rp, 'receipt')
    expect(
      (await reviewer.request.get(base + '/api/v1/admin/review-appeal-tasks/' + f.id)).status(),
    ).toBe(404)
    expect(
      (await reviewer.request.head(base + '/api/v1/admin/review-appeal-tasks/' + f.id)).status(),
    ).toBe(404)
    await page.goto('/account/teams/' + f.team + '/received-reviews/' + f.a + '/appeal/decision')
    await expect(page.locator('.decision-note')).toHaveText(sharedNote)
    await capture(page, 'recipient')
    const author = await a.newPage()
    await author.goto('/account/teams/' + f.team + '/reviews/' + f.b + '/appeal-decision')
    await expect(author.locator('.decision-note')).toHaveText(sharedNote)
    expect(await author.locator('body').innerText()).not.toContain(reason)
    await expect(author.locator('script').filter({ hasText: '合成双方' })).toHaveCount(0)
    await capture(author, 'author')
    await page.goto(f.own)
    await expect(page.getByRole('heading', { name: /^任务已结案：/ })).toBeVisible()
    await expect(page.getByRole('button', { name: '保存审核授权', exact: true })).toBeDisabled()
    await capture(page, 'closed')
    await saveAuthorization(page, false) // fifth write in this real default-rate bucket
    await expect(
      page.getByRole('checkbox', { name: '允许指定独立审核员处理本份申诉', exact: true }),
    ).toBeDisabled()
    await rp.getByRole('button', { name: '重新核对结案权限', exact: true }).click()
    await rp.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
    await expect(rp.getByRole('heading', { name: '未找到可访问的资料', exact: true })).toBeVisible()
    await capture(rp, 'revoked')
    await nextMinute()
    for (const [version, enabled] of [
      [1, false],
      [2, true],
    ] as const)
      await write(a, '/me/teams/' + f.team + '/reviews/' + f.b + '/score-sharing', {
        policyVersion: 'RECIPIENT_SCORES_V1',
        expectedVersion: version,
        allowScores: enabled,
        confirmed: true,
      })
    expect(
      (await context.request.get(base + '/api/v1' + f.root.replace('/appeal', ''))).status(),
    ).toBe(404)
    expect(
      (await a.request.get(base + '/api/v1/me/teams/' + f.team + '/reviews/' + f.b)).status(),
    ).toBe(200)
    const guest = await browser.newPage({ baseURL: base })
    try {
      await guest.goto('/account/teams/' + f.team + '/received-reviews/' + f.a + '/appeal/decision')
      await expect(guest.getByRole('heading', { name: '登录后继续', exact: true })).toBeVisible()
      await capture(guest, 'guest')
    } finally {
      await guest.close()
    }
  } finally {
    await a.close()
    await reviewer.close()
    if (f) cleanup(f.a, f.b, f.team)
    credentials.clear()
  }
})
test('real keep decision preserves separate author sharing predicates', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(240000)
  const a = await browser.newContext({ baseURL: base }),
    reviewer = await browser.newContext({ baseURL: base })
  let f: Awaited<ReturnType<typeof submitted>> | undefined
  try {
    await nextMinute()
    f = await submitted(a, context)
    await staff(reviewer, 'ADMIN')
    await nextMinute()
    await grantAndClaim(page, reviewer, f)
    const rp = await reviewer.newPage()
    await rp.goto('/admin/review-appeal-tasks/' + f.id + '/decision')
    await fillDecision(rp, 'KEEP_RULES')
    await rp.getByRole('button', { name: '确认提交结案', exact: true }).click()
    await expect(rp.getByText(/结案回执已确认/)).toBeVisible()
    await page.goto('/account/teams/' + f.team + '/received-reviews/' + f.a + '/appeal/decision')
    await expect(
      page.getByRole('heading', { name: '已结案：维持现有展示规则', exact: true }),
    ).toBeVisible()
    await expect(page.locator('.decision-note')).toHaveText(sharedNote)
    await capture(page, 'keep')
    expect(
      (await context.request.get(base + '/api/v1' + f.root.replace('/appeal', ''))).status(),
    ).toBe(200)
    await write(a, '/me/teams/' + f.team + '/reviews/' + f.b + '/score-sharing', {
      policyVersion: 'RECIPIENT_SCORES_V1',
      expectedVersion: 1,
      allowScores: false,
      confirmed: true,
    })
    expect(
      (await context.request.get(base + '/api/v1' + f.root.replace('/appeal', ''))).status(),
    ).toBe(404)
  } finally {
    await a.close()
    await reviewer.close()
    if (f) cleanup(f.a, f.b, f.team)
    credentials.clear()
  }
})

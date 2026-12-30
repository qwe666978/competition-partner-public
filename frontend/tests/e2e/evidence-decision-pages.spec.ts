import { test, expect, type Page } from '@playwright/test'
import { evidenceFixture, reviewConsent } from './helpers/evidence-review'
import { account, write, freshMinute } from './helpers/experience-source'
import { localReviewer, closeLocalReviewer } from './helpers/local-reviewer'

test.use({ trace: 'off', actionTimeout: 20000 })
const decisionConsent = '我确认已核对本次版本、目标及所选材料，并理解结案后不能改写或继续访问材料'
async function capture(page: Page, name: string) {
  for (const width of [1280, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/decision-${name}-${width}.png`,
      fullPage: true,
    })
  }
}
async function choose(page: Page, decision: string, note: string) {
  await page.getByRole('combobox', { name: '审核决定（必选）', exact: true }).selectOption(decision)
  await page.getByLabel('审核说明（必填，1～1000字）', { exact: true }).fill(note)
  await page.getByRole('checkbox', { name: decisionConsent, exact: true }).check()
}
async function apply(page: Page, root: string) {
  await page.goto(root)
  await expect(page.getByRole('checkbox', { name: /材料 1/ })).not.toBeChecked()
  await expect(page.getByRole('checkbox', { name: reviewConsent, exact: true })).not.toBeChecked()
  await page.getByRole('checkbox', { name: /材料 1/ }).check()
  await page.getByRole('checkbox', { name: reviewConsent, exact: true }).check()
  await page.getByRole('button', { name: '提交材料审核申请', exact: true }).click()
  await page.getByRole('link', { name: '查看本次申请当前状态', exact: true }).click()
  await expect(page).toHaveURL(/\/evidence-reviews\/[0-9a-f-]{36}$/)
  return page.url().split('/').at(-1)!
}
async function claim(page: Page, id: string) {
  await page.goto('http://127.0.0.1:5173/admin/evidence-review-tasks')
  await page
    .locator(`[data-request-id="${id}"]`)
    .getByRole('radio', { name: '选择领取此任务', exact: true })
    .check()
  await page.getByRole('checkbox', { name: /我确认仅为本次任务/ }).check()
  await page.getByRole('button', { name: '领取审核任务', exact: true }).click()
  await page.getByRole('link', { name: '打开本次领取任务', exact: true }).click()
  await expect(
    page.getByRole('heading', { name: '合成审核经历（非真实）', exact: true }),
  ).toBeVisible()
}

test('real rejection renewed consent and approval preserve private version conclusions and close access', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(300000)
  await freshMinute()
  const f = await evidenceFixture(context),
    root = `/account/experiences/${f.id}/revisions/1/evidence-reviews`,
    api = `/api/v1/me/experiences/${f.id}/revisions/1/evidence-reviews`
  const reviewer = await localReviewer(browser)
  try {
    const first = await apply(page, root)
    await claim(reviewer.page, first)
    const note = '合成说明：仅本版材料需补充。<img src=x onerror="alert(1)"> 驳回不等于认定造假。'
    await choose(reviewer.page, 'REJECTED', note)
    await capture(reviewer.page, 'form')
    await reviewer.page.getByRole('button', { name: '确认提交审核结论', exact: true }).click()
    await expect(
      reviewer.page.getByRole('heading', { name: '审核结案回执', exact: true }),
    ).toBeVisible()
    await expect(
      reviewer.page.getByRole('heading', { name: '合成审核经历（非真实）', exact: true }),
    ).toHaveCount(0)
    await page.getByRole('button', { name: '重新读取当前状态', exact: true }).click()
    await expect(page.getByRole('heading', { name: '材料审核驳回', exact: true })).toBeVisible()
    await expect(page.getByText(note, { exact: true })).toBeVisible()
    expect(await page.locator('img[src=x]').count()).toBe(0)
    await expect(page.getByRole('button', { name: '撤回审核授权', exact: true })).toHaveCount(0)
    await capture(page, 'rejected')
    expect(
      (
        await reviewer.context.request.get(
          `http://127.0.0.1:5173/api/v1/admin/evidence-review-tasks/${first}/files/${f.file}/download`,
        )
      ).status(),
    ).toBe(404)
    await freshMinute()
    await page.getByRole('link', { name: '重新选择材料并申请', exact: true }).click()
    await expect(page.getByRole('checkbox', { name: /材料 1/ })).not.toBeChecked()
    await capture(page, 'renew')
    const next = await apply(page, root)
    expect(next).not.toBe(first)
    await claim(reviewer.page, next)
    await choose(
      reviewer.page,
      'APPROVED',
      '合成说明：指定版本、目标与本次材料相符，不代表主办方确认。',
    )
    await reviewer.page.getByRole('button', { name: '确认提交审核结论', exact: true }).click()
    await expect(
      reviewer.page.getByRole('heading', { name: '审核结案回执', exact: true }),
    ).toBeVisible()
    await page.getByRole('button', { name: '重新读取当前状态', exact: true }).click()
    await expect(page.getByRole('heading', { name: '材料审核通过', exact: true })).toBeVisible()
    await expect(page.getByRole('link', { name: '重新选择材料并申请', exact: true })).toHaveCount(0)
    await capture(page, 'approved')
    const current = (await (await context.request.get(`/api/v1/me/experiences/${f.id}`)).json())
      .data
    expect(current.visibility).toBe('PRIVATE')
    expect(current.sourceType).toBe('USER_CLAIM')
    expect(current.version).toBe(1)
    await page.goto(root)
    await expect(page.getByText('材料审核通过 · 申请状态版本 3', { exact: false })).toBeVisible()
    await page.getByRole('checkbox', { name: /材料 1/ }).check()
    await page.getByRole('checkbox', { name: reviewConsent, exact: true }).check()
    await page.getByRole('button', { name: '提交材料审核申请', exact: true }).click()
    await expect(page.getByText(/该版本和目标已有通过结论/)).toBeVisible()
    expect((await (await context.request.get(api)).json()).data.total).toBe(2)
    const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      await account(other)
      expect((await other.request.get(`${api}/${next}`)).status()).toBe(404)
    } finally {
      await other.close()
    }
  } finally {
    await closeLocalReviewer(reviewer.context)
  }
})

test('real committed decision with a lost receipt retries original key and body without reopening files', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(300000)
  await freshMinute()
  const f = await evidenceFixture(context),
    api = `/api/v1/me/experiences/${f.id}/revisions/1/evidence-reviews`
  const reviewer = await localReviewer(browser)
  try {
    const request = await write(context, `/me/experiences/${f.id}/revisions/1/evidence-reviews`, {
      awardId: null,
      policyVersion: 'EVIDENCE_REVIEW_V1',
      fileIds: [f.file],
      consentAccepted: true,
    })
    await write(reviewer.context, `/admin/evidence-review-tasks/${request.requestId}/claim`, {
      expectedRequestVersion: 1,
    })
    await freshMinute()
    await reviewer.page.goto(
      `http://127.0.0.1:5173/admin/evidence-review-tasks/${request.requestId}`,
    )
    const seen: { key: string | undefined; body: unknown; receipt: unknown }[] = []
    await reviewer.page.route(
      `**/api/v1/admin/evidence-review-tasks/${request.requestId}/decision`,
      async (route) => {
        const response = await route.fetch()
        expect(response.status()).toBe(200)
        seen.push({
          key: route.request().headers()['idempotency-key'],
          body: route.request().postDataJSON(),
          receipt: (await response.json()).data,
        })
        if (seen.length === 1) return route.abort('failed')
        return route.fulfill({ response })
      },
    )
    await choose(reviewer.page, 'APPROVED', '合成原请求恢复说明')
    await reviewer.page.getByRole('button', { name: '确认提交审核结论', exact: true }).click()
    await expect(reviewer.page.getByText(/结果尚未确认/)).toBeVisible()
    await expect(
      reviewer.page.getByRole('button', { name: '下载授权材料 1', exact: true }),
    ).toBeDisabled()
    await expect(
      reviewer.page.getByRole('combobox', { name: '审核决定（必选）', exact: true }),
    ).toBeDisabled()
    await reviewer.page.getByRole('button', { name: '重试原请求', exact: true }).click()
    await expect(
      reviewer.page.getByRole('heading', { name: '审核结案回执', exact: true }),
    ).toBeVisible()
    expect(seen).toHaveLength(2)
    expect(seen[1]).toEqual(seen[0])
    expect(seen[0]!.key).toBeTruthy()
    await expect(
      reviewer.page.getByRole('heading', { name: '合成审核经历（非真实）', exact: true }),
    ).toHaveCount(0)
    await page.goto(
      `/account/experiences/${f.id}/revisions/1/evidence-reviews/${request.requestId}`,
    )
    await expect(page.getByRole('heading', { name: '材料审核通过', exact: true })).toBeVisible()
    expect((await (await context.request.get(api)).json()).data.total).toBe(1)
    expect(
      (
        await reviewer.context.request.get(
          `http://127.0.0.1:5173/api/v1/admin/evidence-review-tasks/${request.requestId}`,
        )
      ).status(),
    ).toBe(404)
    await freshMinute()
  } finally {
    await closeLocalReviewer(reviewer.context)
  }
})

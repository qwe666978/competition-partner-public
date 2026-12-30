import { test, expect, type Page } from '@playwright/test'
import {
  base,
  reason,
  user,
  seed,
  prepare,
  staff,
  cleanup,
  nextMinute,
  credentials,
  capture as capturePage,
} from './helpers/review-appeal'
const capture = (p: Page, s: string) => capturePage(p, s, 'review-appeal-acceptance')
test('one continuous private appeal, independent review, decision and both notification journey', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(300000)
  const author = await browser.newContext({ baseURL: base }),
    reviewer = await browser.newContext({ baseURL: base })
  let f: { a: string; b: string; team: string } | undefined
  try {
    await nextMinute()
    const a = await user(author),
      b = await user(context),
      team = seed(a, b)
    f = { a, b, team }
    await prepare(author, context, team, a, b)
    await staff(reviewer, 'MODERATOR')
    const root = '/account/teams/' + team + '/received-reviews/' + a
    await page.goto(root + '/appeal')
    await expect(page.getByText('尚无首次展示记录。', { exact: false })).toBeVisible()
    await capture(page, 'start')
    await page.getByRole('link', { name: '返回收到的五维评价', exact: true }).click()
    await expect(
      page.getByRole('heading', { name: '该对象给本人的五维', exact: true }),
    ).toBeVisible()
    await page.getByRole('link', { name: '查看本人申诉日期与记录', exact: true }).click()
    await expect(page.getByRole('heading', { name: '填写私有申诉', exact: true })).toBeVisible()
    expect(await page.locator('body').innerText()).not.toContain('处理结论尚未开放')
    await page.getByRole('textbox', { name: '申诉理由', exact: true }).fill(reason)
    await page
      .getByRole('checkbox', {
        name: '我已核对团队、评价作者和理由，确认提交后不能普通编辑或撤回',
        exact: true,
      })
      .check()
    await page.getByRole('button', { name: '确认提交私有申诉', exact: true }).click()
    await expect(page.getByText(/申诉提交回执已确认/)).toBeVisible()
    await page.getByRole('button', { name: '重新读取申诉资料', exact: true }).click()
    await expect(page.getByRole('heading', { name: '本人已保存的申诉', exact: true })).toBeVisible()
    await capture(page, 'appeal')
    const own = (
      await (
        await context.request.get(
          base + '/api/v1/me/teams/' + team + '/received-reviews/' + a + '/appeal',
        )
      ).json()
    ).data
    const id = own.id
    expect(typeof id).toBe('string')
    await nextMinute() // Four setup writes plus the appeal used the unchanged five-write budget.
    await page.getByRole('link', { name: '管理本份申诉审核授权', exact: true }).click()
    await page
      .getByRole('checkbox', { name: '允许指定独立审核员处理本份申诉', exact: true })
      .check()
    await page
      .getByRole('checkbox', {
        name: '我已核对申诉对象、审核范围和选择，确认保存本次审核授权',
        exact: true,
      })
      .check()
    await page.getByRole('button', { name: '保存审核授权', exact: true }).click()
    await expect(page.getByText(/审核授权操作回执已确认/)).toBeVisible()
    await capture(page, 'authorization')
    const rp = await reviewer.newPage()
    await rp.goto('/admin/review-appeal-tasks')
    await expect(rp.getByRole('heading', { name: '任务 ' + id, exact: true })).toBeVisible()
    await rp.getByRole('radio', { name: '选择领取此任务', exact: true }).check()
    await rp
      .getByRole('checkbox', {
        name: '我确认仅为本次申诉审阅必要内容，不转发或另作他用',
        exact: true,
      })
      .check()
    await rp.getByRole('button', { name: '领取申诉审核任务', exact: true }).click()
    await expect(rp.getByText(/领取回执已确认/)).toBeVisible()
    await rp.getByRole('link', { name: '打开本次领取任务', exact: true }).click()
    await expect(rp.locator('.appeal-reason')).toHaveText(reason)
    await capture(rp, 'claim')
    await rp.getByRole('link', { name: '填写结案结果', exact: true }).click()
    await expect(rp.getByLabel('双方可见的处理说明', { exact: true })).toHaveValue('')
    await rp.getByLabel('结案结果', { exact: true }).selectOption('HIDE_RECEIVED')
    const note = '合成连续验收说明：停止本方向展示，不代表官方认定。'
    await rp.getByLabel('双方可见的处理说明', { exact: true }).fill(note)
    await rp
      .getByRole('checkbox', {
        name: '我已核对结果及双方可见说明，确认结案不可普通改写且停止审核正文访问',
        exact: true,
      })
      .check()
    await rp.getByRole('button', { name: '确认提交结案', exact: true }).click()
    await expect(rp.getByText(/结案回执已确认/)).toBeVisible()
    await capture(rp, 'decision')
    const ap = await author.newPage()
    for (const [p, c, isAuthor] of [
      [page, context, false],
      [ap, author, true],
    ] as const) {
      await p.goto('/notifications')
      await expect(
        p.getByRole('heading', { name: '合作评价申诉处理结果已更新', exact: true }),
      ).toBeVisible()
      expect(await p.locator('body').innerText()).not.toContain(note)
      expect(await p.locator('body').innerText()).not.toContain(reason)
      await p.getByRole('link', { name: '查看相关事项', exact: true }).click()
      await expect(p.locator('.decision-note')).toHaveText(note)
      expect(
        (await (await c.request.get(base + '/api/v1/notifications')).json()).data.unreadCount,
      ).toBe(1)
      await capture(p, isAuthor ? 'author' : 'recipient')
    }
    await page.goto(root + '/appeal/review-authorization')
    await expect(page.getByRole('heading', { name: /^任务已结案：/ })).toBeVisible()
    expect(await page.locator('body').innerText()).not.toContain('重新授权仍由原人处理')
    await capture(page, 'closed')
    expect(
      (await reviewer.request.get(base + '/api/v1/admin/review-appeal-tasks/' + id)).status(),
    ).toBe(404)
    expect(
      (
        await context.request.get(base + '/api/v1/me/teams/' + team + '/received-reviews/' + a)
      ).status(),
    ).toBe(404)
  } finally {
    await author.close()
    await reviewer.close()
    if (f) cleanup(f.a, f.b, f.team)
    credentials.clear()
  }
})

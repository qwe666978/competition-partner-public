import { openTeamRequirement } from './helpers/account-navigation'
import { randomUUID } from 'node:crypto'
import { expect, test, type BrowserContext, type Page } from '@playwright/test'
import { localReviewer, closeLocalReviewer } from './helpers/local-reviewer'
import type { Team } from '../../src/features/team/api'
import type { PositionCooperationDraft } from '../../src/features/team/position-cooperation/api'

// Real local HTTP/MySQL with explicitly synthetic accounts and event. No real official verification.
test.use({ trace: 'off' }) // Persistent reviewer credentials must not enter browser traces.
const site = 'http://127.0.0.1:5173'
async function read<T>(context: BrowserContext, path: string): Promise<T> {
  const response = await context.request.get(site + '/api/v1' + path)
  expect(response.status(), await response.text()).toBe(200)
  return (await response.json()).data as T
}
async function write<T>(
  context: BrowserContext,
  path: string,
  data: unknown,
  method = 'POST',
  expected = 200,
): Promise<T> {
  const csrf = await read<{ headerName: string; token: string }>(context, '/auth/csrf')
  const response = await context.request.fetch(site + '/api/v1' + path, {
    method,
    data,
    headers: { [csrf.headerName]: csrf.token, 'Idempotency-Key': randomUUID() },
  })
  expect(response.status(), await response.text()).toBe(expected)
  return (await response.json()).data as T
}
async function register(context: BrowserContext) {
  const email = `position-cooperation-${randomUUID()}@example.test`,
    password = `Synthetic-${randomUUID()}`
  await write(
    context,
    '/auth/register',
    { email, password, nickname: '合成岗位方式测试（非真实）', ageBand: 'ADULT' },
    'POST',
    201,
  )
  await write(context, '/auth/login', { email, password })
}
async function save(page: Page, path: string, button = '保存岗位合作方式', expected = 200) {
  const result = page.waitForResponse(
    (r) => new URL(r.url()).pathname === '/api/v1' + path && r.request().method() === 'PUT',
  )
  if (button === '保存岗位合作方式')
    await page.getByRole('checkbox', { name: '确认保存本次岗位合作方式', exact: true }).check()
  await page.getByRole('button', { name: button, exact: true }).click()
  const response = await result
  expect(response.status(), await response.text()).toBe(expected)
  return response
}
test('real captain edits position cooperation, recovers unknown results and preserves reviewed history', async ({
  browser,
}) => {
  test.setTimeout(240000)
  const owner = await browser.newContext({ baseURL: site, viewport: { width: 1440, height: 1000 } })
  const outsider = await browser.newContext({ baseURL: site })
  const reviewer = await localReviewer(browser)
  let teamId = ''
  try {
    // Each complete scenario stays below the production 20 team writes/minute quota.
    const pause = Math.ceil(Date.now() / 60000) * 60000 - Date.now() + 150
    test.info().annotations.push({
      type: 'rate-limit-pacing',
      description: `wait ${pause}ms for a fresh minute; no limiter disabled`,
    })
    await new Promise((resolve) => setTimeout(resolve, pause))
    await register(owner)
    await register(outsider)
    const now = Date.now(),
      day = 86400000
    const content = {
      title: `岗位方式合成演示-${randomUUID()}（非真实赛事）`,
      categoryCode: 'TECHNOLOGY',
      summary: '仅验证本地真实事务，非真实赛事及官方认证。',
      eligibilityText: '自动化合成说明，不证明资格。',
      entryMode: 'TEAM',
      minMembers: 2,
      maxMembers: 5,
      locationMode: 'ONLINE',
      locationText: null,
      registrationOpensAt: new Date(now - day).toISOString(),
      registrationClosesAt: new Date(now + 7 * day).toISOString(),
      startsAt: null,
      endsAt: null,
      timeZone: 'Asia/Shanghai',
      sourceObservedAt: null,
      announcementUrl: 'https://example.com/synthetic-tags-notice',
      registrationUrl: 'https://example.com/synthetic-tags-register',
      registrationSuspension: 'UNREPORTED',
      eventProgress: 'SCHEDULED',
    }
    const source = await write<{ id: string; version: number }>(
      owner,
      '/me/competition-drafts',
      {
        identity: {
          seriesName: `合成目标系列-${randomUUID()}`,
          organizer: '自动化合成机构，非真实主办方',
          editionCode: 'synthetic',
          editionName: '合成演示届次',
          scopeCode: 'MAIN',
          scopeName: null,
        },
        content,
      },
      'POST',
      201,
    )
    const submitted = await write<{ revisionId: string; version: number }>(
      owner,
      `/me/competition-drafts/${source.id}/submit`,
      { expectedVersion: source.version },
    )
    const sourceReview = `/admin/competition-submissions/${submitted.revisionId}`
    const claim = await write<{ version: number }>(reviewer.context, sourceReview + '/claim', {
      expectedVersion: submitted.version,
    })
    await write(reviewer.context, sourceReview + '/approve', {
      expectedVersion: claim.version,
      checks: {
        sourceChecked: true,
        eligibilityChecked: true,
        rulesAndDatesChecked: true,
        domainsChecked: true,
        duplicatesChecked: true,
      },
    })
    const teamContent = {
      expectedCompetitionRevisionId: Number(submitted.revisionId),
      name: '合成目标团队（非真实）',
      goal: '原自由文字不推断结构化目标',
      capacity: 3,
      recruitmentDeadline: new Date(now + day).toISOString(),
      eligibilityAcknowledged: true,
    }
    teamId = (await write<{ id: string }>(owner, `/competitions/${source.id}/teams`, teamContent))
      .id
    const teamPath = `/me/teams/${teamId}`,
      timePath = teamPath + '/position-cooperation-draft'
    const draftBody = {
      expectedVersion: 1,
      content: teamContent,
      cooperationMode: 'ONLINE',
      captainPositionCode: 'DEV',
      positions: [{ code: 'DEV', title: '合成协作岗位', targetCount: 3, skills: [] }],
    }
    await write(owner, teamPath + '/recruitment-draft', draftBody, 'PUT')
    await write(
      owner,
      teamPath + '/matching-draft',
      { expectedVersion: 2, goals: ['AWARD'], cooperationPreferences: ['ASYNC'] },
      'PUT',
    )
    const page = await owner.newPage(),
      stale = await owner.newPage()
    let personalReads = 0,
      writes = 0
    for (const p of [page, stale])
      p.on('request', (r) => {
        if (r.url().includes('/api/v1/me/matching-profile')) personalReads++
        if (new URL(r.url()).pathname === '/api/v1' + timePath && r.method() === 'PUT') writes++
      })
    await page.goto(`/account/teams/${teamId}`)
    await openTeamRequirement(page, '合作方式')
    await expect(page.getByRole('heading', { name: '岗位合作方式', exact: true })).toBeVisible()
    await expect(page.locator('#cooperation-mode-0')).toHaveValue('UNKNOWN')
    await expect(page.getByRole('button', { name: '保存岗位合作方式', exact: true })).toBeDisabled()
    await page.locator('#cooperation-mode-0').selectOption('BOTH_REQUIRED')
    expect(writes).toBe(0)
    await expect(page.locator('#cooperation-mode-0 option')).toHaveCount(5)
    await page.screenshot({
      path: 'test-results/position-cooperation-filled-1440.png',
      fullPage: true,
      animations: 'disabled',
    })
    await page.setViewportSize({ width: 1280, height: 900 })
    expect(
      await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    ).toBe(true)
    await page.screenshot({
      path: 'test-results/position-cooperation-filled-1280.png',
      fullPage: true,
      animations: 'disabled',
    })
    const saved = await save(page, timePath)
    expect(saved.request().postDataJSON()).toEqual({
      expectedVersion: 3,
      positions: [
        {
          positionCode: 'DEV',
          cooperationRequirement: 'BOTH_REQUIRED',
        },
      ],
    })
    await expect(
      page.getByText('岗位合作方式已保存。送审后才形成新的审核快照。', { exact: true }),
    ).toBeVisible()
    expect(
      (await read<PositionCooperationDraft>(owner, timePath)).positions[0]!.cooperationRequirement,
    ).toBe('BOTH_REQUIRED')
    await stale.goto(`/account/teams/${teamId}/position-cooperation`)
    await stale.locator('#cooperation-mode-0').selectOption('EITHER')
    await write(owner, teamPath + '/recruitment-draft', { ...draftBody, expectedVersion: 4 }, 'PUT')
    await save(stale, timePath, '保存岗位合作方式', 409)
    await expect(stale.getByText(/当前输入已保留/)).toBeVisible()
    await expect(stale.locator('#cooperation-mode-0')).toHaveValue('EITHER')
    await stale.getByRole('button', { name: '重新读取岗位合作方式', exact: true }).click()
    await stale.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
    await expect(stale.locator('#cooperation-mode-0')).toHaveValue('BOTH_REQUIRED')
    let lostBody: unknown, lostKey: string | undefined
    await stale.route(
      '**/api/v1' + timePath,
      async (route) => {
        if (route.request().method() !== 'PUT') {
          await route.continue()
          return
        }
        lostBody = route.request().postDataJSON()
        lostKey = route.request().headers()['idempotency-key']
        const committed = await route.fetch()
        expect(committed.status()).toBe(200)
        await route.abort('failed')
      },
      { times: 1 },
    )
    await stale.locator('#cooperation-mode-0').selectOption('OFFLINE_ONLY')
    await stale.locator('#position-cooperation-confirm').check()
    await stale.getByRole('button', { name: '保存岗位合作方式', exact: true }).click()
    await expect(stale.getByText(/保存结果尚未确认/)).toBeVisible()
    await expect(stale.locator('#cooperation-mode-0')).toBeDisabled()
    await stale.screenshot({
      path: 'test-results/position-cooperation-uncertain.png',
      fullPage: true,
      animations: 'disabled',
    })
    const replay = await save(stale, timePath, '重试原保存')
    expect(replay.request().postDataJSON()).toEqual(lostBody)
    expect(replay.request().headers()['idempotency-key']).toBe(lostKey)
    expect((await read<Team>(owner, teamPath)).version).toBe(6)
    const first = await write<{ id: string }>(owner, teamPath + '/recruitment-submissions', {
      expectedVersion: 6,
      eligibilityAcknowledged: true,
    })
    const reviewPath = '/admin/team-recruitment-submissions/' + first.id
    await write(reviewer.context, reviewPath + '/claim', { expectedVersion: 1 })
    await reviewer.page.goto(reviewPath)
    await expect(reviewer.page.getByText('合作方式要求：必须线下', { exact: true })).toBeVisible()
    await expect(
      reviewer.page.getByText('该岗位要求线下合作。城市、场地及可达范围仍须另外核对。', {
        exact: true,
      }),
    ).toBeVisible()
    await reviewer.page.screenshot({
      path: 'test-results/position-cooperation-review.png',
      fullPage: true,
      animations: 'disabled',
    })
    await page.goto(`/account/teams/${teamId}/position-cooperation`)
    await expect(page.locator('#cooperation-mode-0')).toBeDisabled()
    await write(owner, teamPath + `/recruitment-submissions/${first.id}/withdraw`, {
      expectedVersion: 7,
      reason: '合成测试撤回，不是真实运营审核',
    })
    await reviewer.page.getByRole('button', { name: '重新读取领取快照', exact: true }).click()
    await expect(reviewer.page.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    await page.reload()
    await expect(page.locator('#cooperation-mode-0')).toBeEnabled()
    await page.locator('#cooperation-mode-0').selectOption('EITHER')
    await save(page, timePath)
    await page.goto(`/account/teams/${teamId}/submissions/${first.id}`)
    await expect(page.getByText('合作方式要求：必须线下', { exact: true })).toBeVisible()
    const second = await write<{ id: string }>(owner, teamPath + '/recruitment-submissions', {
      expectedVersion: 9,
      eligibilityAcknowledged: true,
    })
    const secondReview = '/admin/team-recruitment-submissions/' + second.id
    await write(reviewer.context, secondReview + '/claim', { expectedVersion: 1 })
    await reviewer.page.goto(secondReview)
    await expect(
      reviewer.page.getByText('合作方式要求：线上或线下均可（满足任一即可）', { exact: true }),
    ).toBeVisible()
    await reviewer.page.route('**/api/v1' + secondReview, async (route) => {
      const actual = await route.fetch()
      expect(actual.status()).toBe(200)
      const payload = await actual.json()
      payload.data.snapshot.positions[0].cooperationRequirement = 'HYBRID'
      await route.fulfill({ response: actual, json: payload })
    })
    await reviewer.page.reload()
    await expect(
      reviewer.page.getByText('岗位合作方式未能完整读取，不能按未填写处理。请重新读取完整快照。', {
        exact: true,
      }),
    ).toBeVisible()
    await expect(
      reviewer.page.getByRole('button', { name: '保存审核通过', exact: true }),
    ).toHaveCount(0)
    await expect(reviewer.page.locator('#recruitment-reject-form')).toHaveCount(0)
    await reviewer.page.unroute('**/api/v1' + secondReview)
    await reviewer.page.reload()
    await expect(
      reviewer.page.getByText('合作方式要求：线上或线下均可（满足任一即可）', { exact: true }),
    ).toBeVisible()
    for (const name of [
      '我已人工核对官方来源和最新规则',
      '我已人工审查参赛资格说明',
      '我已人工核对岗位配置与人数规则',
      '我已人工审查招募内容安全',
    ])
      await reviewer.page.getByRole('checkbox', { name, exact: true }).check()
    await reviewer.page
      .getByLabel('审核通过说明（最多800字符）', { exact: true })
      .fill('自动化合成测试，并非人工或官方核验')
    await reviewer.page.getByRole('button', { name: '保存审核通过', exact: true }).click()
    await expect(reviewer.page.getByText('审核通过已保存', { exact: true })).toBeVisible()
    await page.goto(`/account/teams/${teamId}/position-cooperation`)
    await expect(page.locator('#cooperation-mode-0')).toBeDisabled()
    expect(personalReads).toBe(0)
    const outsiderResult = await outsider.request.get(site + '/api/v1' + timePath)
    expect(outsiderResult.status()).toBe(404)
  } finally {
    try {
      if (teamId) {
        const current = await read<Team>(owner, `/me/teams/${teamId}`)
        if (current.lifecycle === 'ACTIVE')
          await write(owner, `/me/teams/${teamId}/dissolve`, {
            expectedVersion: current.version,
            reason: '合成浏览器测试结束，保留历史',
          })
      }
    } finally {
      await owner.close()
      await outsider.close()
      await closeLocalReviewer(reviewer.context)
    }
  }
})
test('guest position-cooperation page never reads private team data', async ({ page }) => {
  let reads = 0
  page.on('request', (r) => {
    if (/\/api\/v1\/me\/teams\//.test(r.url())) reads++
  })
  await page.goto('/account/teams/1/position-cooperation')
  await expect(page.getByText('登录后继续', { exact: true })).toBeVisible()
  await expect(page.locator('#cooperation-mode-0')).toHaveCount(0)
  expect(reads).toBe(0)
})

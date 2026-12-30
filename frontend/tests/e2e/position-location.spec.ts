import { openTeamRequirement } from './helpers/account-navigation'
import { randomUUID } from 'node:crypto'
import { expect, test, type BrowserContext } from '@playwright/test'
import { localReviewer, closeLocalReviewer } from './helpers/local-reviewer'
import type { Team } from '../../src/features/team/api'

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
test('real frozen location is visible to owner and assigned reviewer, malformed rules block decisions', async ({
  browser,
}) => {
  test.setTimeout(240000)
  const owner = await browser.newContext({ baseURL: site, viewport: { width: 1440, height: 1000 } })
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
    const teamPath = `/me/teams/${teamId}`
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

    const editor = await owner.newPage()
    await editor.goto('/account/teams/' + teamId)
    await openTeamRequirement(editor, '地点条件')
    await expect(editor.getByRole('heading', { name: '岗位地点条件', exact: true })).toBeVisible()
    await editor.locator('#location-mode-0').selectOption('SELECTED_CITIES')
    await editor.getByRole('button', { name: '查询城市', exact: true }).click()
    await expect(editor.getByText(/第 1 页，共/)).toBeVisible()
    await editor.locator('#location-mode-0').selectOption('ANY_CITY')
    for (const width of [1440, 1280]) {
      await editor.setViewportSize({ width, height: 1000 })
      expect(
        await editor.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
      ).toBe(true)
      await editor.screenshot({
        path: 'output/playwright/position-location-editor-' + width + '.png',
        fullPage: true,
      })
    }
    await editor.getByRole('checkbox', { name: '确认保存本次岗位地点条件', exact: true }).check()
    const saving = editor.waitForResponse(
      (r) =>
        new URL(r.url()).pathname === '/api/v1' + teamPath + '/position-location-draft' &&
        r.request().method() === 'PUT',
    )
    await editor.getByRole('button', { name: '保存岗位地点条件', exact: true }).click()
    const saved = await saving
    expect(saved.status()).toBe(200)
    expect(saved.request().postDataJSON()).toEqual({
      expectedVersion: 3,
      positions: [{ positionCode: 'DEV', mode: 'ANY_CITY', cityIds: [] }],
    })
    await expect(
      editor.getByText('岗位地点条件已保存。送审后才形成新的审核快照。', { exact: true }),
    ).toBeVisible()
    const submittedTeam = await write<{ id: string }>(
      owner,
      teamPath + '/recruitment-submissions',
      { expectedVersion: 4, eligibilityAcknowledged: true },
    )
    const page = await owner.newPage()
    await page.goto('/account/teams/' + teamId + '/submissions/' + submittedTeam.id)
    await expect(page.getByText('地点条件（送审时）：不限城市', { exact: true })).toBeVisible()
    const reviewPath = '/admin/team-recruitment-submissions/' + submittedTeam.id
    await write(reviewer.context, reviewPath + '/claim', { expectedVersion: 1 })
    await reviewer.page.goto(reviewPath)
    await expect(
      reviewer.page.getByText('地点条件（送审时）：不限城市', { exact: true }),
    ).toBeVisible()
    for (const width of [1440, 1280]) {
      await reviewer.page.setViewportSize({ width, height: 1000 })
      expect(
        await reviewer.page.evaluate(
          () => document.documentElement.scrollWidth <= window.innerWidth,
        ),
      ).toBe(true)
      await reviewer.page.screenshot({
        path: 'output/playwright/position-location-review-' + width + '.png',
        fullPage: true,
        animations: 'disabled',
      })
    }
    // Controlled invalid API response; real server still retains its valid frozen rule.
    await reviewer.page.route('**/api/v1' + reviewPath, async (route) => {
      const actual = await route.fetch()
      expect(actual.status()).toBe(200)
      const payload = await actual.json()
      payload.data.snapshot.positions[0].locationRequirement = {
        mode: 'ANY_CITY',
        cities: [{ id: '1', regionName: '受控错误', cityName: '受控错误' }],
      }
      await route.fulfill({ response: actual, json: payload })
    })
    await reviewer.page.reload()
    await expect(reviewer.page.getByText(/地点条件未能完整读取/)).toBeVisible()
    await expect(
      reviewer.page.getByRole('button', { name: '保存审核通过', exact: true }),
    ).toHaveCount(0)
    await expect(reviewer.page.locator('#recruitment-reject-form')).toHaveCount(0)
    await reviewer.page.unroute('**/api/v1' + reviewPath)
    await reviewer.page.reload()
    await expect(
      reviewer.page.getByText('地点条件（送审时）：不限城市', { exact: true }),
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
      .fill('自动化合成测试，非人工或官方核验')
    await reviewer.page.getByRole('button', { name: '保存审核通过', exact: true }).click()
    await expect(reviewer.page.getByText('审核通过已保存', { exact: true })).toBeVisible()
    await page.reload()
    await expect(page.getByText('地点条件（送审时）：不限城市', { exact: true })).toBeVisible()
  } finally {
    try {
      if (teamId) {
        const current = await read<Team>(owner, '/me/teams/' + teamId)
        if (current.lifecycle === 'ACTIVE')
          await write(owner, '/me/teams/' + teamId + '/dissolve', {
            expectedVersion: current.version,
            reason: '合成地点测试结束，保留历史',
          })
      }
    } finally {
      await owner.close()
      await closeLocalReviewer(reviewer.context)
    }
  }
})

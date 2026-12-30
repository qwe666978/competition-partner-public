import { openTeamRequirement } from './helpers/account-navigation'
import { randomUUID } from 'node:crypto'
import { expect, test, type BrowserContext, type Page } from '@playwright/test'
import { localReviewer, closeLocalReviewer } from './helpers/local-reviewer'
import type { Team } from '../../src/features/team/api'
import type { ScheduleDraft } from '../../src/features/team/schedule/api'
import type { SubmissionSnapshot } from '../../src/features/team/submissions/api'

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
  const email = `schedule-${randomUUID()}@example.test`,
    password = `Synthetic-${randomUUID()}`
  await write(
    context,
    '/auth/register',
    { email, password, nickname: '合成协作时间测试（非真实）', ageBand: 'ADULT' },
    'POST',
    201,
  )
  await write(context, '/auth/login', { email, password })
}
async function save(page: Page, path: string, button = '保存团队时间', expected = 200) {
  const result = page.waitForResponse(
    (r) => new URL(r.url()).pathname === '/api/v1' + path && r.request().method() === 'PUT',
  )
  if (button === '保存团队时间')
    await page.getByRole('checkbox', { name: '确认保存本次团队时间', exact: true }).check()
  await page.getByRole('button', { name: button, exact: true }).click()
  const response = await result
  expect(response.status(), await response.text()).toBe(expected)
  return response
}
test('real captain edits local schedule, preserves snapshots and safely recovers conflicts and lost receipts', async ({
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
      title: `协作时间合成演示-${randomUUID()}（非真实赛事）`,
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
      schedulePath = teamPath + '/schedule-draft'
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
    let writes = 0,
      personalReads = 0
    const observe = (request: import('@playwright/test').Request) => {
      if (
        new URL(request.url()).pathname === '/api/v1' + schedulePath &&
        request.method() === 'PUT'
      )
        writes++
      if (new URL(request.url()).pathname === '/api/v1/me/matching-profile') personalReads++
    }
    page.on('request', observe)
    stale.on('request', observe)
    await page.goto(`/account/teams/${teamId}`)
    await openTeamRequirement(page, '可合作时间')
    await expect(page.getByRole('heading', { name: '团队可合作时间', exact: true })).toBeVisible()
    await expect(page.getByLabel('团队时区', { exact: true })).toHaveValue('')
    await expect(
      page.getByText('尚未填写时间，不会被视为随时有空。', { exact: true }),
    ).toBeVisible()
    await expect(page.getByRole('button', { name: '保存团队时间', exact: true })).toBeDisabled()
    await page.getByLabel('团队时区', { exact: true }).fill('Asia/Shanghai')
    await page.getByRole('button', { name: '添加时段', exact: true }).click()
    await page.getByLabel('星期 1', { exact: true }).selectOption('7')
    await page.getByLabel('开始时间 1', { exact: true }).fill('23:00')
    await page.getByRole('checkbox', { name: '结束于当天 24:00', exact: true }).check()
    const from = new Date(now).toISOString().slice(0, 10),
      to = new Date(now + 35 * day).toISOString().slice(0, 10)
    await page.locator('#valid-from-0').fill(from)
    await page.locator('#valid-to-0').fill(to)
    await page.getByRole('button', { name: '添加时段', exact: true }).click()
    await page.getByLabel('星期 2', { exact: true }).selectOption('7')
    await page.getByLabel('开始时间 2', { exact: true }).fill('23:00')
    await page.getByLabel('结束时间 2', { exact: true }).fill('23:30')
    await expect(page.getByText(/第1段和第2段在有效日期内重复或重叠/)).toBeVisible()
    await expect(page.getByRole('button', { name: '保存团队时间', exact: true })).toBeDisabled()
    expect(writes).toBe(0)
    await page.getByLabel('星期 2', { exact: true }).selectOption('1')
    await page.getByLabel('开始时间 2', { exact: true }).fill('00:00')
    await page.getByLabel('结束时间 2', { exact: true }).fill('01:00')
    const saved = await save(page, schedulePath)
    expect(saved.request().postDataJSON()).toEqual({
      expectedVersion: 3,
      timeZone: 'Asia/Shanghai',
      availability: [
        { weekday: 1, startMinute: 0, endMinute: 60, validFrom: null, validTo: null },
        { weekday: 7, startMinute: 1380, endMinute: 1440, validFrom: from, validTo: to },
      ],
    })
    await expect(
      page.getByText('团队时间已保存。送审后才形成新的审核快照。', { exact: true }),
    ).toBeVisible()
    await expect(page.getByLabel('星期 1', { exact: true })).toHaveValue('1')
    expect((await read<Team>(owner, teamPath)).version).toBe(4)
    expect(
      (await read<{ matching: { goals: string[] } }>(owner, teamPath + '/matching-draft')).matching
        .goals,
    ).toEqual(['AWARD'])
    await stale.goto(`/account/teams/${teamId}/schedule`)
    await stale.getByLabel('团队时区', { exact: true }).fill('UTC')
    await write(
      owner,
      teamPath + '/recruitment-draft',
      {
        ...draftBody,
        expectedVersion: 4,
        content: { ...teamContent, goal: '另一个正文表单已保存，非真实承诺' },
      },
      'PUT',
    )
    await save(stale, schedulePath, '保存团队时间', 409)
    await expect(stale.getByText(/当前输入已保留/)).toBeVisible()
    await expect(stale.getByLabel('团队时区', { exact: true })).toHaveValue('UTC')
    await stale.screenshot({
      path: 'test-results/team-schedule-conflict.png',
      fullPage: true,
      animations: 'disabled',
    })
    await stale.getByRole('button', { name: '重新读取团队时间', exact: true }).click()
    await expect(
      stale.getByText('重新读取会放弃本页未保存的时间和未确认保存正文。是否继续？', {
        exact: true,
      }),
    ).toBeVisible()
    await stale.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
    await expect(stale.getByLabel('团队时区', { exact: true })).toHaveValue('Asia/Shanghai')
    for (const width of [1280, 1440]) {
      await stale.setViewportSize({ width, height: 1000 })
      expect(await stale.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      await stale.screenshot({
        path: `test-results/team-schedule-editor-${width}.png`,
        fullPage: true,
        animations: 'disabled',
      })
    }
    let lostBody: unknown, lostKey: string | undefined
    await stale.route(
      '**/api/v1' + schedulePath,
      async (route) => {
        if (route.request().method() !== 'PUT') {
          await route.continue()
          return
        }
        lostBody = route.request().postDataJSON()
        lostKey = route.request().headers()['idempotency-key']
        const result = await route.fetch()
        expect(result.status()).toBe(200)
        await route.abort('failed')
      },
      { times: 1 },
    )
    const beforeLost = writes
    await stale.getByLabel('团队时区', { exact: true }).fill('America/New_York')
    await stale.getByRole('checkbox', { name: '确认保存本次团队时间', exact: true }).check()
    await stale.getByRole('button', { name: '保存团队时间', exact: true }).click()
    await expect(stale.getByText(/保存结果尚未确认/)).toBeVisible()
    expect(writes).toBe(beforeLost + 1)
    await expect(stale.getByRole('button', { name: '添加时段', exact: true })).toBeDisabled()
    await expect(stale.getByRole('button', { name: /^移除时段 [0-9]+$/ }).first()).toBeDisabled()
    await stale.screenshot({
      path: 'test-results/team-schedule-uncertain.png',
      fullPage: true,
      animations: 'disabled',
    })
    expect((await read<Team>(owner, teamPath)).version).toBe(6)
    const replay = await save(stale, schedulePath, '重试原保存')
    expect(replay.request().postDataJSON()).toEqual(lostBody)
    expect(replay.request().headers()['idempotency-key']).toBe(lostKey)
    await expect(
      stale.getByText('团队时间已保存。送审后才形成新的审核快照。', { exact: true }),
    ).toBeVisible()
    expect((await read<Team>(owner, teamPath)).version).toBe(6)
    const original = (await read<ScheduleDraft>(owner, schedulePath)).schedule
    const first = await write<{ id: string }>(owner, teamPath + '/recruitment-submissions', {
      expectedVersion: 6,
      eligibilityAcknowledged: true,
    })
    const firstReview = `/admin/team-recruitment-submissions/${first.id}`
    await write(reviewer.context, firstReview + '/claim', { expectedVersion: 1 })
    await reviewer.page.goto(firstReview)
    const firstFrozen = reviewer.page.getByRole('region', {
      name: '该次提交的团队时间',
      exact: true,
    })
    await expect(firstFrozen).toContainText('America/New_York')
    await expect(firstFrozen).toContainText('周日 23:00～24:00')
    await reviewer.page.screenshot({
      path: 'test-results/team-schedule-review-filled.png',
      fullPage: true,
      animations: 'disabled',
    })
    await page.goto(`/account/teams/${teamId}/schedule`)
    await expect(page.getByLabel('团队时区', { exact: true })).toBeDisabled()
    await write(owner, teamPath + `/recruitment-submissions/${first.id}/withdraw`, {
      expectedVersion: 7,
      reason: '合成撤回时间，测试历史保留',
    })
    await reviewer.page.getByRole('button', { name: '重新读取领取快照', exact: true }).click()
    await expect(reviewer.page.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    await expect(
      reviewer.page.getByRole('region', { name: '该次提交的团队时间', exact: true }),
    ).toHaveCount(0)
    await page.reload()
    await page
      .getByRole('button', { name: /^移除时段 [0-9]+$/ })
      .first()
      .click()
    await page
      .getByRole('button', { name: /^移除时段 [0-9]+$/ })
      .first()
      .click()
    await page.getByLabel('团队时区', { exact: true }).fill('UTC')
    await save(page, schedulePath)
    await expect(
      page.getByText('尚未填写时间，不会被视为随时有空。', { exact: true }),
    ).toBeVisible()
    expect((await read<ScheduleDraft>(owner, schedulePath)).schedule).toEqual({
      timeZone: 'UTC',
      availability: [],
    })
    expect(
      (await read<SubmissionSnapshot>(owner, teamPath + '/recruitment-submissions/' + first.id))
        .schedule,
    ).toEqual(original)
    await page.goto(`/account/teams/${teamId}/submissions/${first.id}`)
    const old = page.getByRole('region', { name: '该次提交的团队时间', exact: true })
    await expect(old).toContainText('America/New_York')
    await expect(old).toContainText('周日 23:00～24:00')
    const second = await write<{ id: string }>(owner, teamPath + '/recruitment-submissions', {
      expectedVersion: 9,
      eligibilityAcknowledged: true,
    })
    const reviewPath = `/admin/team-recruitment-submissions/${second.id}`
    await write(reviewer.context, reviewPath + '/claim', { expectedVersion: 1 })
    await reviewer.page.goto(reviewPath)
    const frozen = reviewer.page.getByRole('region', { name: '该次提交的团队时间', exact: true })
    await expect(frozen).toContainText('团队时区：UTC')
    await expect(frozen).toContainText('未填写 / 未知，不代表全天可用')
    for (const name of [
      '我已人工核对官方来源和最新规则',
      '我已人工审查参赛资格说明',
      '我已人工核对岗位配置与人数规则',
      '我已人工审查招募内容安全',
    ])
      await reviewer.page.getByRole('checkbox', { name, exact: true }).check()
    await reviewer.page
      .getByLabel('审核通过说明（最多800字符）', { exact: true })
      .fill('自动化合成时间测试，不代表实际人工或官方核验')
    const approved = reviewer.page.waitForResponse(
      (r) => new URL(r.url()).pathname === '/api/v1' + reviewPath + '/approve',
    )
    await reviewer.page.getByRole('button', { name: '保存审核通过', exact: true }).click()
    expect((await approved).status()).toBe(200)
    const publicResponse = await owner.request.get(site + '/api/v1/teams/' + teamId)
    expect(publicResponse.status()).toBe(200)
    const publicBody = await publicResponse.json()
    expect(publicBody.data).not.toHaveProperty('schedule')
    expect(JSON.stringify(publicBody)).not.toContain('availability')
    for (const context of [outsider, reviewer.context]) {
      expect((await context.request.get(site + '/api/v1' + schedulePath)).status()).toBe(404)
      const denied = await context.newPage()
      await denied.goto(`/account/teams/${teamId}/schedule`)
      await expect(denied.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
      await expect(denied.getByLabel('团队时区', { exact: true })).toHaveCount(0)
      if (context === outsider)
        await denied.screenshot({
          path: 'test-results/team-schedule-denied.png',
          fullPage: true,
          animations: 'disabled',
        })
    }
    await page.goto(`/account/teams/${teamId}/schedule`)
    await expect(page.getByLabel('团队时区', { exact: true })).toBeDisabled()
    expect(personalReads).toBe(0)
  } finally {
    try {
      if (teamId) {
        const current = await read<Team>(owner, `/me/teams/${teamId}`)
        if (current.lifecycle === 'ACTIVE')
          await write(owner, `/me/teams/${teamId}/dissolve`, {
            expectedVersion: current.version,
            reason: '合成时间浏览器测试结束，历史保留',
          })
      }
    } finally {
      await owner.close()
      await outsider.close()
      await closeLocalReviewer(reviewer.context)
    }
  }
})
test('guest schedule page requests no private team data', async ({ page }) => {
  let reads = 0
  page.on('request', (request) => {
    if (/\/api\/v1\/me\/teams\//.test(request.url())) reads++
  })
  await page.goto('/account/teams/1/schedule')
  await expect(page.getByText('登录后继续', { exact: true })).toBeVisible()
  await expect(page.getByLabel('团队时区', { exact: true })).toHaveCount(0)
  await page.screenshot({
    path: 'test-results/team-schedule-guest.png',
    fullPage: true,
    animations: 'disabled',
  })
  expect(reads).toBe(0)
})

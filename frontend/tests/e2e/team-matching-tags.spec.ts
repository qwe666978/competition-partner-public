import { openTeamRequirement } from './helpers/account-navigation'
import { randomUUID } from 'node:crypto'
import { expect, test, type BrowserContext, type Page } from '@playwright/test'
import { localReviewer, closeLocalReviewer } from './helpers/local-reviewer'
import type { Team } from '../../src/features/team/api'
import type { MatchingDraft } from '../../src/features/team/matching-tags/api'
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
  const email = `tags-${randomUUID()}@example.test`,
    password = `Synthetic-${randomUUID()}`
  await write(
    context,
    '/auth/register',
    { email, password, nickname: '合成目标偏好测试（非真实）', ageBand: 'ADULT' },
    'POST',
    201,
  )
  await write(context, '/auth/login', { email, password })
}
async function save(page: Page, path: string, button = '保存合作目标与偏好', expected = 200) {
  const result = page.waitForResponse(
    (r) => new URL(r.url()).pathname === '/api/v1' + path && r.request().method() === 'PUT',
  )
  if (button === '保存合作目标与偏好')
    await page.getByRole('checkbox', { name: '确认保存本次团队目标与偏好', exact: true }).check()
  await page.getByRole('button', { name: button, exact: true }).click()
  const response = await result
  expect(response.status(), await response.text()).toBe(expected)
  return response
}
test('real captain saves, resolves shared-version conflict and lost receipt, then freezes tags for independent review', async ({
  browser,
}) => {
  test.setTimeout(180000)
  const owner = await browser.newContext({ baseURL: site, viewport: { width: 1440, height: 1000 } })
  const outsider = await browser.newContext({ baseURL: site })
  const reviewer = await localReviewer(browser)
  let teamId = ''
  try {
    // Different scenarios share the same real-IP quota. Start with a fresh minute.
    const pause = Math.ceil(Date.now() / 60000) * 60000 - Date.now() + 150
    test.info().annotations.push({
      type: 'rate-limit-pacing',
      description: `wait ${pause}ms; limiter unchanged`,
    })
    await new Promise((resolve) => setTimeout(resolve, pause))
    await register(owner)
    await register(outsider)
    const now = Date.now(),
      day = 86400000
    const content = {
      title: `目标偏好合成演示-${randomUUID()}（非真实赛事）`,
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
      matchingPath = teamPath + '/matching-draft'
    const draftBody = {
      expectedVersion: 1,
      content: teamContent,
      cooperationMode: 'ONLINE',
      captainPositionCode: 'DEV',
      positions: [{ code: 'DEV', title: '合成协作岗位', targetCount: 3, skills: [] }],
    }
    await write(owner, teamPath + '/recruitment-draft', draftBody, 'PUT')
    const page = await owner.newPage(),
      stale = await owner.newPage()
    await page.goto(`/account/teams/${teamId}`)
    await openTeamRequirement(page, '目标与偏好')
    const confirm = page.getByRole('checkbox', { name: '确认保存本次团队目标与偏好', exact: true })
    await expect(
      page.getByRole('heading', { name: '团队合作目标与偏好', exact: true }),
    ).toBeVisible()
    await expect(page.getByText('未选择目标，保存后按未知处理。', { exact: true })).toBeVisible()
    await expect(confirm).not.toBeChecked()
    await page.locator('input[value=LEARNING]').check()
    await page.locator('input[value=AWARD]').check()
    await page.locator('input[value=ASYNC]').check()
    const saved = await save(page, matchingPath)
    expect(saved.request().postDataJSON()).toEqual({
      expectedVersion: 2,
      goals: ['AWARD', 'LEARNING'],
      cooperationPreferences: ['ASYNC'],
    })
    await expect(
      page.getByText('合作目标与偏好已保存。送审后才形成新的审核快照。', { exact: true }),
    ).toBeVisible()
    expect((await read<Team>(owner, teamPath)).version).toBe(3)
    expect((await read<Team>(owner, teamPath)).goal).toBe(teamContent.goal)
    await stale.goto(`/account/teams/${teamId}/matching`)
    await stale.locator('input[value=PORTFOLIO]').check()
    // The ordinary draft editor shares team.version but must retain controlled tags.
    await write(
      owner,
      teamPath + '/recruitment-draft',
      {
        ...draftBody,
        expectedVersion: 3,
        content: { ...teamContent, goal: '另一个表单已保存的自由文字' },
      },
      'PUT',
    )
    expect((await read<MatchingDraft>(owner, matchingPath)).matching).toEqual({
      goals: ['AWARD', 'LEARNING'],
      cooperationPreferences: ['ASYNC'],
    })
    await save(stale, matchingPath, '保存合作目标与偏好', 409)
    await expect(stale.getByText(/当前输入已保留/)).toBeVisible()
    await expect(stale.locator('input[value=PORTFOLIO]')).toBeChecked()
    await stale.screenshot({
      path: 'test-results/team-matching-conflict.png',
      fullPage: true,
      animations: 'disabled',
    })
    await stale.getByRole('button', { name: '重新读取目标与偏好', exact: true }).click()
    await expect(
      stale.getByText('重新读取会放弃本页未保存的选择和未确认保存正文。是否继续？', {
        exact: true,
      }),
    ).toBeVisible()
    await stale.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
    await expect(stale.locator('input[value=PORTFOLIO]')).not.toBeChecked()
    await expect(stale.locator('input[value=LEARNING]')).toBeChecked()
    for (const width of [1280, 1440]) {
      await stale.setViewportSize({ width, height: 1000 })
      expect(await stale.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      await stale.screenshot({
        path: `test-results/team-matching-editor-${width}.png`,
        fullPage: true,
        animations: 'disabled',
      })
    }
    // Commit through real backend/MySQL, then deliberately lose the browser response.
    let lostBody: unknown,
      lostKey: string | undefined,
      attempts = 0
    stale.on('request', (request) => {
      if (
        new URL(request.url()).pathname === '/api/v1' + matchingPath &&
        request.method() === 'PUT'
      )
        attempts++
    })
    await stale.route(
      '**/api/v1' + matchingPath,
      async (route) => {
        if (route.request().method() !== 'PUT') {
          await route.continue()
          return
        }
        lostBody = route.request().postDataJSON()
        lostKey = route.request().headers()['idempotency-key']
        const response = await route.fetch()
        expect(response.status()).toBe(200)
        await route.abort('failed')
      },
      { times: 1 },
    ) // Installed after all reads; only the next browser PUT loses its response.
    await stale.locator('input[value=PORTFOLIO]').check()
    await stale.getByRole('checkbox', { name: '确认保存本次团队目标与偏好', exact: true }).check()
    await stale.getByRole('button', { name: '保存合作目标与偏好', exact: true }).click()
    await expect(stale.getByText(/保存结果尚未确认/)).toBeVisible()
    await expect(stale.locator('input[value=AWARD]')).toBeDisabled()
    expect(attempts).toBe(1)
    await stale.screenshot({
      path: 'test-results/team-matching-uncertain.png',
      fullPage: true,
      animations: 'disabled',
    })
    expect((await read<Team>(owner, teamPath)).version).toBe(5)
    const replay = await save(stale, matchingPath, '重试原保存')
    expect(replay.request().postDataJSON()).toEqual(lostBody)
    expect(replay.request().headers()['idempotency-key']).toBe(lostKey)
    expect(attempts).toBe(2)
    await expect(
      stale.getByText('合作目标与偏好已保存。送审后才形成新的审核快照。', { exact: true }),
    ).toBeVisible()
    expect((await read<Team>(owner, teamPath)).version).toBe(5)
    const firstTags = (await read<MatchingDraft>(owner, matchingPath)).matching
    expect(firstTags).toEqual({
      goals: ['AWARD', 'LEARNING', 'PORTFOLIO'],
      cooperationPreferences: ['ASYNC'],
    })
    // First frozen snapshot remains unchanged after withdrawal and a different private save.
    const first = await write<{ id: string }>(owner, teamPath + '/recruitment-submissions', {
      expectedVersion: 5,
      eligibilityAcknowledged: true,
    })
    await page.goto(`/account/teams/${teamId}/matching`)
    await expect(page.locator('input[value=AWARD]')).toBeDisabled()
    expect(
      (await read<SubmissionSnapshot>(owner, teamPath + '/recruitment-submissions/' + first.id))
        .matching,
    ).toEqual(firstTags)
    await write(owner, teamPath + `/recruitment-submissions/${first.id}/withdraw`, {
      expectedVersion: (await read<Team>(owner, teamPath)).version,
      reason: '合成撤回后调整目标',
    })
    await page.reload()
    for (const code of ['AWARD', 'LEARNING', 'PORTFOLIO', 'ASYNC'])
      await page.locator(`input[value=${code}]`).uncheck()
    await save(page, matchingPath)
    await expect(page.getByText('未选择目标，保存后按未知处理。', { exact: true })).toBeVisible()
    const emptyTags = { goals: [], cooperationPreferences: [] }
    expect((await read<MatchingDraft>(owner, matchingPath)).matching).toEqual(emptyTags)
    await page.goto(`/account/teams/${teamId}/submissions/${first.id}`)
    const oldSnapshot = page.getByRole('region', { name: '该次提交的合作目标与偏好', exact: true })
    await expect(oldSnapshot).toContainText('争取奖项、学习成长、完成作品')
    await expect(oldSnapshot).toContainText('接受异步协作')
    const second = await write<{ id: string }>(owner, teamPath + '/recruitment-submissions', {
      expectedVersion: (await read<Team>(owner, teamPath)).version,
      eligibilityAcknowledged: true,
    })
    const reviewPath = `/admin/team-recruitment-submissions/${second.id}`
    await write(reviewer.context, reviewPath + '/claim', { expectedVersion: 1 })
    expect(
      (await read<{ snapshot: SubmissionSnapshot }>(reviewer.context, reviewPath)).snapshot
        .matching,
    ).toEqual(emptyTags)
    await reviewer.page.goto(reviewPath.replace('/api/v1', ''))
    const frozen = reviewer.page.getByRole('region', {
      name: '该次提交的合作目标与偏好',
      exact: true,
    })
    await expect(frozen).toContainText('结构化合作目标：未填写 / 未知')
    await expect(frozen).toContainText('结构化合作偏好：未填写 / 未知')
    await reviewer.page.screenshot({
      path: 'test-results/team-matching-review.png',
      fullPage: true,
      animations: 'disabled',
    })
    // Synthetic fixture review only; these checkboxes do not represent real human or official verification.
    for (const name of [
      '我已人工核对官方来源和最新规则',
      '我已人工审查参赛资格说明',
      '我已人工核对岗位配置与人数规则',
      '我已人工审查招募内容安全',
    ])
      await reviewer.page.getByRole('checkbox', { name, exact: true }).check()
    await reviewer.page
      .getByLabel('审核通过说明（最多800字符）', { exact: true })
      .fill('自动化合成测试，不是实际人工或官方核验')
    const approved = reviewer.page.waitForResponse(
      (r) => new URL(r.url()).pathname === '/api/v1' + reviewPath + '/approve',
    )
    await reviewer.page.getByRole('button', { name: '保存审核通过', exact: true }).click()
    expect((await approved).status()).toBe(200)
    const publicResponse = await owner.request.get(site + '/api/v1/teams/' + teamId)
    expect(publicResponse.status()).toBe(200)
    const publicBody = await publicResponse.json()
    expect(publicBody.data).not.toHaveProperty('matching')
    expect(JSON.stringify(publicBody)).not.toContain('cooperationPreferences')
    // A moderator has no bypass to the captain's editor. An unrelated authenticated user is denied too.
    for (const context of [outsider, reviewer.context]) {
      expect((await context.request.get(site + '/api/v1' + matchingPath)).status()).toBe(404)
      const denied = await context.newPage()
      await denied.goto(`/account/teams/${teamId}/matching`)
      await expect(denied.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
      await expect(denied.getByRole('checkbox')).toHaveCount(0)
      if (context === outsider)
        await denied.screenshot({
          path: 'test-results/team-matching-denied.png',
          fullPage: true,
          animations: 'disabled',
        })
      await expect(denied.getByText('合成目标团队（非真实）', { exact: true })).toHaveCount(0)
    }
    // Current matching draft is not reopened by reading approved snapshots.
    await page.goto(`/account/teams/${teamId}/matching`)
    await expect(page.getByText(/已审时请先返回团队详情明确开启招募修订/)).toBeVisible()
    await expect(page.locator('input[value=AWARD]')).toBeDisabled()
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
test('guest matching editor requests no private team data', async ({ page }) => {
  let reads = 0
  page.on('request', (request) => {
    if (/\/api\/v1\/me\/teams\//.test(request.url())) reads++
  })
  await page.goto('/account/teams/1/matching')
  await expect(page.getByText('登录后继续', { exact: true })).toBeVisible()
  await expect(page.getByRole('checkbox')).toHaveCount(0)
  await page.screenshot({
    path: 'test-results/team-matching-guest.png',
    fullPage: true,
    animations: 'disabled',
  })
  expect(reads).toBe(0)
})

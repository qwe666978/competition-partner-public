import { openTeamMenu } from './helpers/account-navigation'
import { randomUUID } from 'node:crypto'
import { expect, test, type APIResponse, type BrowserContext, type Page } from '@playwright/test'
import { localReviewer, closeLocalReviewer } from './helpers/local-reviewer'
import type { Team } from '../../src/features/team/api'

// Real local APIs and database. Synthetic accounts/source approvals do not verify real events.
test.use({ trace: 'off' }) // Persistent reviewer credentials never enter browser traces.
const site = 'http://127.0.0.1:5173'
interface SourceDraft {
  id: string
  version: number
  revisionId: string
  content: Record<string, unknown>
}
interface TeamSubmission {
  id: string
  reviewVersion: number
}
async function limited(send: () => Promise<APIResponse>) {
  let response = await send()
  if (response.status() === 429) {
    const seconds = Number(response.headers()['retry-after'])
    expect(seconds).toBeGreaterThan(0)
    expect(seconds).toBeLessThanOrEqual(60)
    test
      .info()
      .annotations.push({ type: 'rate-limit-wait', description: `${seconds}s, one bounded retry` })
    await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
    response = await send()
  }
  return response
}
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
  const token = await read<{ headerName: string; token: string }>(context, '/auth/csrf')
  const key = randomUUID()
  const response = await limited(() =>
    context.request.fetch(site + '/api/v1' + path, {
      method,
      data,
      headers: { [token.headerName]: token.token, 'Idempotency-Key': key },
    }),
  )
  expect(response.status(), await response.text()).toBe(expected)
  return (await response.json()).data as T
}
async function register(context: BrowserContext) {
  const email = `source-browser-${randomUUID()}@example.test`,
    password = `Synthetic-${randomUUID()}`
  await write(
    context,
    '/auth/register',
    { email, password, nickname: '合成迁移测试用户（非真实）', ageBand: 'ADULT' },
    'POST',
    201,
  )
  await write(context, '/auth/login', { email, password })
}
async function fromPage(page: Page, path: string, button: string) {
  const response = page.waitForResponse(
    (r) => new URL(r.url()).pathname === '/api/v1' + path && r.request().method() === 'POST',
  )
  await page.getByRole('button', { name: button, exact: true }).click()
  let result = await response
  if (result.status() === 429) {
    const seconds = Number(result.headers()['retry-after'])
    expect(seconds).toBeGreaterThan(0)
    expect(seconds).toBeLessThanOrEqual(60)
    const originalBody = result.request().postDataJSON(),
      originalKey = result.request().headers()['idempotency-key']
    test.info().annotations.push({ type: 'rate-limit-wait', description: `${seconds}s, UI retry` })
    await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
    const retry = page.waitForResponse(
      (r) => new URL(r.url()).pathname === '/api/v1' + path && r.request().method() === 'POST',
    )
    await page.getByRole('button', { name: button, exact: true }).click()
    result = await retry
    expect(result.request().postDataJSON()).toEqual(originalBody)
    expect(result.request().headers()['idempotency-key']).toBe(originalKey)
  }
  expect(result.status(), await result.text()).toBe(200)
  return result
}

test('real captain previews a changed source, withdraws old review, migrates and re-reviews without rebinding old requests', async ({
  browser,
}) => {
  test.setTimeout(300000)
  const owner = await browser.newContext({ baseURL: site, viewport: { width: 1440, height: 1000 } })
  const member = await browser.newContext({ baseURL: site })
  const candidate = await browser.newContext({ baseURL: site })
  const reviewer = await localReviewer(browser)
  let teamId = ''
  try {
    for (const context of [owner, member, candidate]) await register(context)
    const page = await owner.newPage(),
      other = await member.newPage()
    const day = 86400000,
      now = Date.now()
    const content = {
      title: `来源迁移浏览器演示-${randomUUID()}（非真实赛事）`,
      categoryCode: 'TECHNOLOGY',
      summary: '仅验证真实站内流程，非真实赛事及官方认证。',
      eligibilityText: '合成新版资格说明，参赛资格仍须主办方核实。',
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
      announcementUrl: 'https://example.com/synthetic-migration-notice',
      registrationUrl: 'https://example.com/synthetic-migration-registration',
      registrationSuspension: 'UNREPORTED',
      eventProgress: 'SCHEDULED',
    }
    const source = await write<SourceDraft>(
      owner,
      '/me/competition-drafts',
      {
        identity: {
          seriesName: `合成迁移系列-${randomUUID()}`,
          organizer: '自动化合成机构，非真实主办方',
          editionCode: 'synthetic',
          editionName: '非真实演示届次',
          scopeCode: 'MAIN',
          scopeName: null,
        },
        content,
      },
      'POST',
      201,
    )
    const scope = source.id,
      sourcePath = '/me/competition-drafts/' + scope
    const publishSource = async () => {
      const draft = await read<SourceDraft>(owner, sourcePath)
      const submitted = await write<SourceDraft>(owner, sourcePath + '/submit', {
        expectedVersion: draft.version,
      })
      const path = '/admin/competition-submissions/' + submitted.revisionId
      const claimed = await write<{ version: number }>(reviewer.context, path + '/claim', {
        expectedVersion: submitted.version,
      })
      await write(reviewer.context, path + '/approve', {
        expectedVersion: claimed.version,
        checks: {
          sourceChecked: true,
          eligibilityChecked: true,
          rulesAndDatesChecked: true,
          domainsChecked: true,
          duplicatesChecked: true,
        },
      })
      return submitted.revisionId
    }
    const updateSource = async (suffix: string) => {
      const original = await read<SourceDraft>(owner, sourcePath)
      await write(owner, sourcePath + '/revisions', { expectedVersion: original.version })
      const draft = await read<SourceDraft>(owner, sourcePath)
      await write(
        owner,
        sourcePath,
        {
          expectedVersion: draft.version,
          content: { ...draft.content, title: content.title + suffix },
        },
        'PUT',
      )
      return publishSource()
    }
    const creationSource = await publishSource()
    const created = await write<{ id: string }>(owner, '/competitions/' + scope + '/teams', {
      expectedCompetitionRevisionId: Number(creationSource),
      name: '合成迁移团队（非真实）',
      goal: '真实事务流程演示，非官方报名',
      capacity: 3,
      recruitmentDeadline: new Date(now + day).toISOString(),
      eligibilityAcknowledged: true,
    })
    teamId = created.id
    const teamPath = '/me/teams/' + teamId
    const migrateFromPage = async () => {
      let seconds = 0
      const observed = (response: import('@playwright/test').Response) => {
        if (
          response.request().method() === 'GET' &&
          response.status() === 429 &&
          new URL(response.url()).pathname.startsWith('/api/v1' + teamPath)
        )
          seconds = Number(response.headers()['retry-after'])
      }
      page.on('response', observed)
      try {
        const result = await fromPage(page, teamPath + '/source-migrations', '确认迁移赛事来源')
        await expect(page.getByRole('status').filter({ hasText: '迁移已保存' })).toBeVisible()
        if (
          await page
            .getByText('迁移已保存，但最新状态尚未读取。请重新预检，不要重复提交。', {
              exact: true,
            })
            .isVisible()
        ) {
          expect(seconds).toBeGreaterThan(0)
          expect(seconds).toBeLessThanOrEqual(60)
          test.info().annotations.push({
            type: 'rate-limit-wait',
            description: `${seconds}s, read-only recovery after saved migration`,
          })
          await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
          let writes = 0
          const countWrite = (request: import('@playwright/test').Request) => {
            if (!['GET', 'HEAD'].includes(request.method())) writes++
          }
          page.on('request', countWrite)
          try {
            await page.getByRole('button', { name: '重新预检来源', exact: true }).click()
            await expect(
              page.getByText('迁移已保存。请核对并编辑私有草稿，再单独提交审核。', { exact: true }),
            ).toBeVisible()
            expect(writes).toBe(0)
          } finally {
            page.off('request', countWrite)
          }
        }
        return result
      } finally {
        page.off('response', observed)
      }
    }
    const detail = () => read<Team>(owner, teamPath)
    const reviewTeam = async (id: string) => {
      const path = '/admin/team-recruitment-submissions/' + id
      const claim = await write<TeamSubmission>(reviewer.context, path + '/claim', {
        expectedVersion: 1,
      })
      await write(reviewer.context, path + '/approve', {
        expectedVersion: claim.reviewVersion,
        reason: '合成测试审核，不是实际人工或官方核验',
        checks: {
          sourceChecked: true,
          eligibilityChecked: true,
          positionsChecked: true,
          contentSafetyChecked: true,
        },
      })
    }
    const submit = async () =>
      write<{ id: string }>(owner, teamPath + '/recruitment-submissions', {
        expectedVersion: (await detail()).version,
        eligibilityAcknowledged: true,
      })
    await write(
      owner,
      teamPath + '/recruitment-draft',
      {
        expectedVersion: 1,
        content: {
          expectedCompetitionRevisionId: Number(creationSource),
          name: '合成迁移团队（非真实）',
          goal: '真实事务流程演示，非官方报名',
          capacity: 3,
          recruitmentDeadline: new Date(now + day).toISOString(),
          eligibilityAcknowledged: true,
        },
        cooperationMode: 'ONLINE',
        captainPositionCode: 'DEV',
        positions: [
          { code: 'DEV', title: '合成队长岗位', targetCount: 1, skills: [] },
          { code: 'DESIGN', title: '合成协作岗位', targetCount: 2, skills: [] },
        ],
      },
      'PUT',
    )
    await reviewTeam((await submit()).id)
    const apply = (context: BrowserContext) =>
      write<{ id: string }>(context, '/teams/' + teamId + '/applications', {
        expectedRecruitmentVersion: 3,
        positionCode: 'DESIGN',
        message: '合成主动申请',
        eligibilityAcknowledged: true,
      })
    const joined = await apply(member)
    await write(owner, teamPath + '/applications/' + joined.id + '/approve', {
      expectedVersion: 1,
      reason: '合成批准入队',
      eligibilityAcknowledged: true,
    })
    const pending = await apply(candidate)
    const roster = await read<{ items: unknown[] }>(owner, teamPath + '/members')
    await write(owner, teamPath + '/recruitment-draft/revise', {
      expectedVersion: (await detail()).version,
    })
    const oldReview = await submit()
    const target = await updateSource(' · 新版')

    await page.goto('/account/teams/' + teamId)
    await openTeamMenu(page, '招募与成员')
    const sourceLink = page.getByRole('link', { name: '核对赛事来源', exact: true })
    await expect(sourceLink).toHaveAttribute(
      'href',
      '/account/teams/' + teamId + '/source-migration',
    )
    await sourceLink.click()
    await expect(
      page.getByText('仍有旧版待审招募，请先到提交记录撤回。', { exact: true }),
    ).toBeVisible()
    await expect(page.getByRole('button', { name: '确认迁移赛事来源', exact: true })).toHaveCount(0)
    await page.getByRole('link', { name: '查看或撤回招募提交', exact: true }).click()
    await page.getByLabel('撤回原因（最多800字符）', { exact: true }).fill('合成迁移前撤回旧版审核')
    await page.getByRole('checkbox', { name: '确认撤回本次待处理招募', exact: true }).check()
    await fromPage(
      page,
      teamPath + '/recruitment-submissions/' + oldReview.id + '/withdraw',
      '撤回招募',
    )
    await page.goto('/account/teams/' + teamId + '/source-migration')
    const migrate = page.getByRole('button', { name: '确认迁移赛事来源', exact: true })
    await expect(migrate).toBeDisabled()
    await page.getByLabel('迁移原因', { exact: true }).fill('核对合成新版后明确迁移')
    for (const width of [1280, 1440]) {
      await page.setViewportSize({ width, height: 1000 })
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      await page.screenshot({
        path: `test-results/source-migration-preview-${width}.png`,
        fullPage: true,
        animations: 'disabled',
      })
    }
    await page
      .getByRole('checkbox', { name: '我已核对新版官方资格、人数和截止要求', exact: true })
      .check()
    await expect(migrate).toBeDisabled()
    await page
      .getByRole('checkbox', {
        name: '我确认迁移来源，并了解旧请求不换绑和招募须重新审核',
        exact: true,
      })
      .check()
    const migrated = await migrateFromPage()
    expect(migrated.request().postDataJSON()).toMatchObject({
      expectedBoundRevisionId: Number(creationSource),
      targetCompetitionRevisionId: Number(target),
      confirmed: true,
      eligibilityAcknowledged: true,
    })
    await expect(
      page.getByText('迁移已保存。请核对并编辑私有草稿，再单独提交审核。', { exact: true }),
    ).toBeVisible()
    expect((await detail()).creationCompetitionRevisionId).toBe(creationSource)
    expect((await detail()).competitionRevisionId).toBe(target)
    expect((await read<{ items: unknown[] }>(owner, teamPath + '/members')).items).toEqual(
      roster.items,
    )
    expect((await owner.request.get(site + '/api/v1/teams/' + teamId)).status()).toBe(404)
    const denied = other.waitForResponse(
      (r) => new URL(r.url()).pathname === '/api/v1' + teamPath && r.request().method() === 'GET',
    )
    await other.goto('/account/teams/' + teamId + '/source-migration')
    expect((await denied).status()).toBe(404)
    await expect(
      other.getByRole('heading', { name: '合成迁移团队（非真实）', exact: true }),
    ).toHaveCount(0)
    await expect(other.getByRole('button', { name: '确认迁移赛事来源', exact: true })).toHaveCount(
      0,
    )
    await page.getByRole('link', { name: '核对与编辑私有草稿', exact: true }).click()
    await openTeamMenu(page, '核对赛事来源、岗位变动和已有提交')
    await expect(
      page.getByText(
        `建队来源 #${creationSource} · 当前工作稿来源 #${target}。来源更新不会改写建队历史，招募仍须单独送审。`,
        { exact: true },
      ),
    ).toBeVisible()
    await page.getByLabel('合作目标', { exact: true }).fill('迁移后的合成新目标（非真实）')
    await page.getByRole('checkbox', { name: /我已核对资格、岗位人数和队长主岗位/ }).check()
    const saving = page.waitForResponse(
      (r) =>
        new URL(r.url()).pathname === '/api/v1' + teamPath + '/recruitment-draft' &&
        r.request().method() === 'PUT',
    )
    await page.getByRole('button', { name: '保存私有招募草稿', exact: true }).click()
    expect((await saving).status()).toBe(200)
    await openTeamMenu(page, '核对赛事来源、岗位变动和已有提交')
    await page.getByRole('link', { name: '查看招募提交记录', exact: true }).click()
    await page
      .getByRole('checkbox', { name: '我已核对已保存草稿及参赛资格，确认提交待处理', exact: true })
      .check()
    const submission = await fromPage(page, teamPath + '/recruitment-submissions', '提交招募待处理')
    await reviewTeam((await submission.json()).data.id)
    expect((await owner.request.get(site + '/api/v1/teams/' + teamId)).status()).toBe(200)
    await write(
      owner,
      teamPath + '/applications/' + pending.id + '/approve',
      { expectedVersion: 1, reason: '旧快照必须拒绝', eligibilityAcknowledged: true },
      'POST',
      409,
    )
    expect((await read<{ items: unknown[] }>(owner, teamPath + '/members')).items).toEqual(
      roster.items,
    )

    await write(owner, teamPath + '/close-recruitment', {
      expectedVersion: (await detail()).version,
      reason: '合成关闭后迁移',
    })
    await updateSource(' · 关闭后再次更新')
    await page.goto('/account/teams/' + teamId + '/source-migration')
    await expect(
      page.getByText('招募目前已关闭，迁移和复审均不会将其重开。', { exact: true }),
    ).toBeVisible()
    await page.getByLabel('迁移原因', { exact: true }).fill('合成关闭状态下再次迁移')
    await page
      .getByRole('checkbox', { name: '我已核对新版官方资格、人数和截止要求', exact: true })
      .check()
    await page
      .getByRole('checkbox', {
        name: '我确认迁移来源，并了解旧请求不换绑和招募须重新审核',
        exact: true,
      })
      .check()
    await migrateFromPage()
    await expect(
      page.getByText('迁移已保存。请核对并编辑私有草稿，再单独提交审核。', { exact: true }),
    ).toBeVisible()
    await reviewTeam((await submit()).id)
    expect((await detail()).recruitmentStatus).toBe('CLOSED')
    expect((await owner.request.get(site + '/api/v1/teams/' + teamId)).status()).toBe(404)
    await page.screenshot({
      path: 'test-results/source-migration-closed.png',
      fullPage: true,
      animations: 'disabled',
    })
  } finally {
    if (teamId) {
      const current = await read<Team>(owner, '/me/teams/' + teamId)
      if (current.lifecycle === 'ACTIVE')
        await write(owner, '/me/teams/' + teamId + '/complete', {
          expectedVersion: current.version,
          reason: '合成测试结束释放关系，历史保留',
          confirmed: true,
        })
    }
    await closeLocalReviewer(reviewer.context)
    await Promise.all([owner.close(), member.close(), candidate.close()])
  }
})

import { randomUUID } from 'node:crypto'
import { expect, type BrowserContext, type Browser } from '@playwright/test'
import { localReviewer, closeLocalReviewer } from './local-reviewer'
export async function freshMinute() {
  await new Promise((r) => setTimeout(r, Math.ceil(Date.now() / 60000) * 60000 - Date.now() + 150))
}
export async function write(
  context: BrowserContext,
  path: string,
  data: unknown,
  method = 'POST',
  status = 200,
) {
  const csrf = (await (await context.request.get('http://127.0.0.1:5173/api/v1/auth/csrf')).json())
    .data
  const response = await context.request.fetch('http://127.0.0.1:5173/api/v1' + path, {
    method,
    data,
    headers: { [csrf.headerName]: csrf.token, 'Idempotency-Key': randomUUID() },
  })
  expect(response.status()).toBe(status)
  return (await response.json()).data
}
export async function account(context: BrowserContext) {
  const email = `synthetic-team-link-${randomUUID()}@example.test`,
    password = `Synthetic-${randomUUID()}`
  await write(
    context,
    '/auth/register',
    { email, password, nickname: '合成关联用户（非真实）', ageBand: 'ADULT' },
    'POST',
    201,
  )
  await write(context, '/auth/login', { email, password })
}
export async function fixture(
  context: BrowserContext,
  browser: Browser,
  options: { withTeam?: boolean; sourceTitle?: string } = {},
) {
  await account(context)
  const reviewer = await localReviewer(browser),
    now = Date.now(),
    day = 86400000
  try {
    const source = await write(
      context,
      '/me/competition-drafts',
      {
        identity: {
          seriesName: '合成关联系列-' + randomUUID(),
          organizer: '合成非真实主办方',
          editionCode: 'synthetic',
          editionName: '非真实届次',
          scopeCode: 'MAIN',
          scopeName: null,
        },
        content: {
          title: options.sourceTitle ?? '合成关联赛事（非真实）',
          categoryCode: 'TECHNOLOGY',
          summary: '自动化合成验证，不是真实赛事或运营核验',
          eligibilityText: '不证明资格',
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
          announcementUrl: 'https://example.com/synthetic-team-link-notice',
          registrationUrl: 'https://example.com/synthetic-team-link-register',
          registrationSuspension: 'UNREPORTED',
          eventProgress: 'SCHEDULED',
        },
      },
      'POST',
      201,
    )
    const submitted = await write(context, `/me/competition-drafts/${source.id}/submit`, {
        expectedVersion: source.version,
      }),
      reviewPath = `/admin/competition-submissions/${submitted.revisionId}`,
      claim = await write(reviewer.context, reviewPath + '/claim', {
        expectedVersion: submitted.version,
      })
    await write(reviewer.context, reviewPath + '/approve', {
      expectedVersion: claim.version,
      checks: {
        sourceChecked: true,
        eligibilityChecked: true,
        rulesAndDatesChecked: true,
        domainsChecked: true,
        duplicatesChecked: true,
      },
    })
    const team =
      options.withTeam === false
        ? null
        : await write(context, `/competitions/${source.id}/teams`, {
            expectedCompetitionRevisionId: Number(submitted.revisionId),
            name: '合成私有队名不应暴露',
            goal: '合成目标',
            capacity: 3,
            recruitmentDeadline: new Date(now + day).toISOString(),
            eligibilityAcknowledged: true,
          })
    const content = {
        title: '合成关联经历（非真实）',
        categoryCode: 'TECHNOLOGY',
        roleText: '自填角色',
        resultText: '自述成果，不是官方核验',
        startDate: null,
        endDate: null,
      },
      experience = await write(context, '/me/experiences', content, 'POST', 201)
    return {
      teamId: team?.id,
      id: experience.id,
      content,
      scopeId: source.id,
      revisionId: submitted.revisionId,
    }
  } finally {
    await closeLocalReviewer(reviewer.context)
  }
}
export async function closeTeam(context: BrowserContext, teamId: string | undefined) {
  if (!teamId) return
  const r = await context.request.get('/api/v1/me/teams/' + teamId)
  expect(r.status()).toBe(200)
  const team = (await r.json()).data
  if (team.lifecycle === 'ACTIVE')
    await write(context, `/me/teams/${teamId}/dissolve`, {
      expectedVersion: team.version,
      reason: '合成关联验证结束，历史保留',
    })
}

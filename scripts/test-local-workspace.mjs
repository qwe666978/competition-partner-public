// 仅由 LocalBrowserCheck 在专用 MySQL 测试库内调用。真实页面、接口、授权和会话，不替换接口响应。
import { chromium } from '../frontend/node_modules/playwright/index.mjs'
import { preview } from '../frontend/node_modules/vite/dist/node/index.js'
import { writeFile } from 'node:fs/promises'
import { resolve } from 'node:path'
import assert from 'node:assert/strict'
import { checkDetailGroups } from './check-detail-navigation.mjs'
import { randomUUID } from 'node:crypto'

const port = Number(process.argv[2])
const flow = process.argv[3]
const out = process.env.ASSISTANT_TEST_OUTPUT
if (
  !Number.isInteger(port) ||
  port < 1024 ||
  port === 8080 ||
  !out ||
  process.env.CP_LOCAL_BROWSER !== '1' ||
  !['esports', 'summary', 'workspace'].includes(flow) ||
  !process.env.DB_URL?.startsWith('jdbc:mysql://127.0.0.1:13318/competition_partner_test?')
)
  throw Error('仅允许在专用测试实例运行')

const chunks = []
for await (const chunk of process.stdin) chunks.push(chunk)
const data = JSON.parse(Buffer.concat(chunks).toString('utf8'))
const base = 'http://127.0.0.1:5182'
const result = { status: 'RUNNING', checks: [], errors: [], requests: [] }
const check = (name) => result.checks.push(name)
let browser, server, active
const button = (page, name) => page.getByRole('button', { name, exact: true })
const see = (page, phrase) => page.getByText(phrase, { exact: false }).first().waitFor()
async function visit(page, path) {
  active = page
  await page.goto(base + path)
}
async function checkWidth(page) {
  const fits = await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)
  assert.equal(fits, true, '桌面布局出现横向溢出')
}
async function fresh() {
  const context = await browser.newContext({
    viewport: { width: 1366, height: 840 },
    serviceWorkers: 'block',
  })
  const page = await context.newPage()
  page.setDefaultTimeout(12000)
  page.on('pageerror', (err) => result.errors.push(err.name))
  await context.route('**/*', (route) => {
    const url = new URL(route.request().url())
    if (
      url.origin !== base ||
      (url.pathname.includes('/assistant/') && route.request().method() !== 'GET')
    ) {
      result.errors.push('非本机或模型写请求')
      return route.abort()
    }
    return route.continue()
  })
  page.on('response', (resp) => {
    const path = new URL(resp.url()).pathname
    if (path.startsWith('/api/')) {
      const event = resp.request().method() + ' ' + path + ' ' + resp.status()
      if (resp.status() >= 500) result.errors.push(event)
      result.requests.push(event)
      if (result.requests.length > 12) result.requests.shift()
    }
  })
  return page
}
async function login(email, password = data.password) {
  const page = await fresh()
  await visit(page, '/login')
  await page.locator('#email').fill(email)
  await page.locator('#password').fill(password)
  await button(page, '登录').click()
  await page.waitForURL((u) => u.pathname !== '/login')
  return page
}
async function confirmClaim(page) {
  page.once('dialog', (dialog) => dialog.accept())
  await button(page, '独立领取').click()
}
async function note(page, message, submit) {
  await page.locator('form textarea').fill(message)
  await page.locator('form input[type=checkbox]').check()
  await button(page, submit).click()
}
async function summary() {
  const visitor = await fresh()
  await visit(visitor, '/resumes/' + data.id)
  const stats = visitor.locator('.review-summary')
  await stats.getByText(/来自\s*3\s*名队友、\s*2\s*支团队/).waitFor()
  assert.equal(await stats.locator('dd').count(), 5)
  const dimensions = await stats
    .locator('dl > div')
    .evaluateAll((rows) =>
      Object.fromEntries(
        rows.map((row) => [
          row.querySelector('dt').textContent.trim(),
          row.querySelector('dd').textContent.trim(),
        ]),
      ),
    )
  assert.deepEqual(dimensions, {
    工作完成度: '5.00',
    沟通能力: '4.00',
    时间观念: '3.00',
    团队协作: '2.00',
    责任心: '1.00',
  })
  assert.doesNotMatch(
    await visitor.locator('body').innerText(),
    /合成说明|申诉理由|评分正文|@example/,
  )
  await checkWidth(visitor)
  check('未登录访客仅见已授权的三名队友、两支团队的五维均值')
  const owner = await login(data.owner)
  await visit(owner, '/account/resume-publication')
  await button(owner, '合作评价汇总设置').click()
  await owner
    .getByText(/至少\s*3|至少三|3 名|3 位|三名/)
    .first()
    .waitFor()
  check('本人可核对汇总授权和样本门槛')
  const grant = owner.locator('.summary-switch')
  await grant.locator('input[type=checkbox]').check()
  await button(grant, '撤回汇总授权').click()
  await button(grant, '开启汇总授权').waitFor()
  await visitor.reload()
  await see(visitor, '合成汇总页')
  assert.equal(await stats.count(), 0)
  await grant.locator('input[type=checkbox]').check()
  await button(grant, '开启汇总授权').click()
  await button(grant, '撤回汇总授权').waitFor()
  await visitor.reload()
  await stats.waitFor()
  assert.equal(await stats.locator('dd').count(), 5)
  check('本人撤回即时隐藏，明确重新授权才恢复本人汇总')
}
async function ranked(page) {
  const card = page.locator('.recommendation-card').first()
  await card.getByText('95 / 100').waitFor()
  assert.ok((await card.locator(':scope > ul li').count()) > 0)
  await card.locator('summary').click()
  const parts = card.locator('details li')
  assert.equal(await parts.count(), 5)
  const weights = (await parts.allInnerTexts()).map((v) => Number(v.match(/权重\s*(\d+)%/)?.[1]))
  assert.deepEqual(
    weights.sort((a, b) => b - a),
    [35, 25, 20, 15, 5],
  )
  assert.doesNotMatch(await card.innerText(), /合成S1|四级|合成ROLE_A|@example/)
}
async function esports() {
  const admin = await login(data.admin)
  await visit(admin, '/admin/matching-games/' + data.game + '/options')
  const kind = admin.getByLabel('管理内容')
  await kind.selectOption('SEASON')
  await see(admin, '合成S1')
  await see(admin, '一级、二级、三级、四级、五级')
  await kind.selectOption('ROLE')
  await see(admin, '合成ROLE_A')
  check('管理员按游戏读取位置和有序赛季')
  const player = await login(data.player)
  await visit(player, '/account/game-profile')
  await see(player, /已保存.*合成ROLE_A.*合成S1.*四级/)
  await visit(player, '/account/game-profile?tab=access')
  await player.getByLabel('赛季段位队长可用摘要').waitFor()
  assert.equal(await player.locator('tbody input[type=checkbox]:checked').count(), 16)
  await checkWidth(player)
  check('本人区服位置、赛季段位与八项使用及摘要授权')
  await visit(player, '/account/matching-candidates?categoryCode=ESPORTS')
  const plain = player.locator('.candidate-list').first()
  await plain.waitFor()
  assert.doesNotMatch(await plain.innerText(), /合成S1|四级|合成ROLE_A|\/ 100/)
  check('电竞待确认列表与普通排序不暴露段位或分数')
  await visit(player, '/account/recommendations?categoryCode=ESPORTS&scopeId=' + data.scope)
  await ranked(player)
  check('电竞本人推荐命中 95 分、有解释，五项权重正确')
  const captain = await login(data.captain)
  await visit(captain, '/account/teams/' + data.team)
  const totalLinks = await checkDetailGroups(captain, '.team-detail-page .team-content', [
    '招募与成员',
    '合作资料与岗位要求',
    '团队状态与交接',
  ])
  check('队长三个分组逐一访问 ' + totalLinks + ' 个子页，后退不收起或改变入口')
  await visit(captain, '/account/teams/' + data.team + '/game-jobs')
  await see(captain, '按 合成S1 核对段位')
  assert.equal(await captain.getByLabel('匹配必需').isChecked(), true)
  await visit(
    captain,
    '/account/teams/' +
      data.team +
      '/recommendations/DEV?expectedRecruitmentVersion=5&candidateId=' +
      data.candidate,
  )
  await ranked(captain)
  await checkWidth(captain)
  check('队长核对岗位要求与双授权推荐，无私人段位和位置明细')

  // 本人保留段位使用权，只撤销队长摘要。另一个真实会话重新读取时应立即失去分数。
  await visit(player, '/account/game-profile?tab=access')
  await player.getByLabel('赛季段位队长可用摘要').uncheck()
  const save = button(player, '保存推荐授权')
  assert.equal(await save.isDisabled(), true)
  await player.getByLabel('我已核对用于推荐和队长摘要的范围').check()
  const written = player.waitForResponse(
    (r) => r.request().method() === 'PUT' && r.url().endsWith('/me/game-permissions'),
  )
  await save.click()
  assert.equal((await written).status(), 200)
  await see(player, '电竞推荐授权已保存')
  await player.reload()
  assert.ok(await player.getByLabel('赛季段位用于推荐').isChecked())
  assert.equal(await player.getByLabel('赛季段位队长可用摘要').isChecked(), false)
  // 页面地址和接口有相同的路径后缀，刷新时只接收该队伍的 JSON 结果。
  const reread = captain.waitForResponse(
    (r) =>
      r.request().method() === 'GET' &&
      new URL(r.url()).pathname === `/api/v1/me/teams/${data.team}/recommendations/DEV`,
  )
  await captain.reload()
  const response = await reread
  assert.equal(response.status(), 200)
  const candidate = (await response.json()).data.items[0]
  assert.equal(candidate.status, 'NEEDS_CONFIRMATION')
  assert.equal(candidate.score, null)
  const updated = captain.locator('.recommendation-card').first()
  await updated.waitFor()
  assert.doesNotMatch(await updated.innerText(), /95\s*\/\s*100|四级|合成S1|合成ROLE_A/)
  await visit(player, '/account/recommendations?categoryCode=ESPORTS&scopeId=' + data.scope)
  await ranked(player)
  check('撤回队长段位摘要立即取消队长侧评分，本人仍可使用原资料')
}
async function reminders(owner) {
  await visit(owner, '/account/reminders')
  const choices = owner.locator('form input[type=checkbox]')
  await choices.first().waitFor()
  assert.equal(await choices.count(), 3)
  for (const choice of await choices.all()) {
    assert.equal(await choice.isChecked(), false)
    await choice.check()
  }
  const save = owner.waitForResponse(
    (r) => r.request().method() === 'PUT' && r.url().endsWith('/me/reminders'),
  )
  await button(owner, '保存提醒设置').click()
  assert.ok((await save).ok())
  await owner.reload()
  await choices.first().waitFor()
  assert.equal(await owner.locator('form input:checked').count(), 3)
  await checkWidth(owner)
  check('提醒默认关闭，本人开启三项后重新加载仍保留')
}
async function reports(owner, admin) {
  await visit(owner, '/account/reports')
  await owner
    .locator('form input[type=text], form input[placeholder="请输入正整数"]')
    .first()
    .fill(String(data.target))
  await note(owner, '专用排练举报，独立核查', '提交举报')
  const history = owner.locator('details.report-history')
  await history.first().waitFor()
  await visit(admin, '/admin/reports')
  await button(admin, '独立领取').waitFor()
  assert.doesNotMatch(await admin.locator('body').innerText(), /专用排练举报/)
  await confirmClaim(admin)
  await see(admin, '专用排练举报，独立核查')
  await admin.locator('form input[type=radio]').last().check()
  await note(admin, '排练核查结论，未作处罚', '确认结案')
  await see(admin, '举报处理已记录')
  await owner.reload()
  await history.first().locator('summary').click()
  await see(owner, '排练核查结论，未作处罚')
  await visit(admin, '/admin/overview')
  await admin.locator('table tbody tr').first().waitFor()
  assert.doesNotMatch(await admin.locator('body').innerText(), /专用排练举报|排练核查结论/)
  check('本人提交举报、领取前隐藏说明、独立结案、本人回执与后台记录脱敏')
}
async function reconsider(owner, admin) {
  const path = '/account/review-followups/' + data.appeal
  await visit(owner, path)
  await note(owner, '只供原审核读取的排练记录', '提交补充说明')
  await see(owner, '已允许原审核员读取')
  const original = await login(data.moderator)
  await visit(original, '/admin/review-appeal-tasks/' + data.appeal)
  await button(original, '读取获授权的补充说明').click()
  await see(original, '只供原审核读取的排练记录')
  await original.getByRole('link', { name: '填写结案结果' }).click()
  await original.getByLabel('结案结果', { exact: true }).selectOption('HIDE_RECEIVED')
  await note(original, '排练初审停止展示', '确认提交结案')
  await see(original, '结案回执已确认')
  check('申诉人单独授权补充说明、原审核员查看并停止展示')
  await visit(owner, path)
  await note(owner, '仅本次授权独立复核的排练说明', '提交复核')
  await see(owner, '等待独立审核员领取')
  await visit(original, '/admin/review-rechecks')
  await see(original, '本页没有可处理的复核')
  await visit(admin, '/admin/review-rechecks')
  await confirmClaim(admin)
  await button(admin, '查看复核内容').click()
  await see(admin, '仅本次授权独立复核的排练说明')
  await see(admin, '排练初审停止展示')
  assert.doesNotMatch(
    await admin.locator('body').innerText(),
    /合成私有申诉理由|只供原审核读取|合成作者私有事实说明/,
  )
  await admin.locator('form select').selectOption('KEEP_RULES')
  await note(admin, '排练恢复按授权规则展示', '提交复核结论')
  await see(admin, '复核已结案')
  await visit(owner, path)
  await see(owner, '排练恢复按授权规则展示')
  check('原审核员不能领取复核，另一人按授权恢复展示，双方私有说明隔离')
}
async function recovery(admin) {
  const mine = '/account/security/recovery'
  const current = await login(data.recover)
  await visit(current, mine)
  await see(current, '本机未配置邮件服务')
  const confirmIdentity = async (page, pwd, submit) => {
    await page.locator('form input[autocomplete=current-password]').fill(pwd)
    await page.locator('form input[type=checkbox]').check()
    await button(page, submit).click()
  }
  await confirmIdentity(current, data.password, '生成新恢复码')
  const offline = await current.locator('code.secret').innerText()
  assert.ok(offline.length >= 16)
  await button(current, '已保存，隐藏恢复码').click()
  assert.equal(await current.locator('code.secret').count(), 0)
  const reset = await fresh()
  await visit(reset, '/forgot-password')
  await see(reset, '本机未配置邮件服务')
  assert.ok(await reset.locator('input[value=RESET]').isDisabled())
  await reset.locator('input[type=email]').fill(data.recover)
  await reset.locator('input[autocomplete=one-time-code]').fill(offline)
  const pwd = randomUUID() + 'A7'
  for (const box of await reset.locator('input[autocomplete=new-password]').all())
    await box.fill(pwd)
  await button(reset, '重设密码').click()
  await reset.waitForURL(
    (u) => u.pathname === '/login' && u.searchParams.get('passwordChanged') === '1',
  )
  assert.equal((await current.request.get(base + '/api/v1/me/recovery')).status(), 401)
  check('离线一次性恢复码找回密码、旧会话失效，邮件未配置时禁用')
  const applicant = await login(data.recover, pwd)
  await visit(applicant, mine)
  await button(applicant, '申请停用').click()
  await see(applicant, '#' + data.recoverId)
  await confirmIdentity(applicant, pwd, '停用账号')
  await button(applicant, '取消申请').waitFor()
  await visit(admin, '/admin/account-requests')
  await admin.getByLabel('账号编号', { exact: true }).fill(String(data.recoverId))
  await button(admin, '查找账号').click()
  await see(admin, '仅查看账号 #' + data.recoverId)
  const row = admin.locator('.row').filter({ hasText: '账号 #' + data.recoverId })
  await button(row, '处理申请').click()
  await admin.getByLabel('受理并停止登录').check()
  await note(admin, '本人已核实，排练停用', '确认处理')
  await button(row, '恢复登录').waitFor()
  await button(admin, '清除筛选').click()
  await see(admin, '查看所有账号')
  await admin.getByLabel('账号编号', { exact: true }).fill(String(data.recoverId))
  await button(admin, '查找账号').click()
  await see(admin, '仅查看账号 #' + data.recoverId)
  await checkWidth(admin)
  assert.equal((await applicant.request.get(base + '/api/v1/me/recovery')).status(), 401)
  await button(row, '恢复登录').click()
  await see(admin, '账号编号只用于查找')
  await note(admin, '排练复核恢复登录', '确认处理')
  await see(admin, '排练复核恢复登录')
  const restored = await login(data.recover, pwd)
  await visit(restored, mine)
  await see(restored, '尚无有效恢复码')
  check('本人复核申请停用、另一管理员受理，原会话失效，恢复后可重新登录')
}
async function workspace() {
  const owner = await login(data.owner)
  const admin = await login(data.admin)
  await reminders(owner)
  await reports(owner, admin)
  await reconsider(owner, admin)
  await recovery(admin)
}
try {
  server = await preview({
    configFile: false,
    root: resolve('frontend'),
    preview: {
      host: '127.0.0.1',
      port: 5182,
      strictPort: true,
      proxy: { '/api': { target: 'http://127.0.0.1:' + port, changeOrigin: false } },
    },
  })
  browser = await chromium.launch({ channel: 'msedge', headless: true })
  await { esports, summary, workspace }[flow]()
  assert.deepEqual(result.errors, [])
  result.status = 'PASSED'
  delete result.requests
} catch (error) {
  // 不记录请求体、恢复码、输入值或页面截图。
  result.status = 'FAILED'
  result.reason = error.name
  result.source = error.stack
    ?.split('\n')
    .filter((line) => line.includes('test-local-workspace.mjs:'))
    .map((line) => line.split('test-local-workspace.mjs:').pop())
  result.path = active && new URL(active.url()).pathname
  process.exitCode = 1
} finally {
  await writeFile(resolve(out, 'local-' + flow + '.json'), JSON.stringify(result, null, 2))
  await browser?.close()
  await server?.close()
}

// Invoked by DesktopLaunchFlow with disposable synthetic users on the isolated MySQL instance.
import { preview } from '../frontend/node_modules/vite/dist/node/index.js'
import { chromium } from '../frontend/node_modules/playwright/index.mjs'
import { readFile, writeFile } from 'node:fs/promises'
import { resolve, dirname } from 'node:path'
import assert from 'node:assert/strict'
import { checkDetailGroups } from './check-detail-navigation.mjs'
import { checkPasswordFlow } from './check-password-flow.mjs'

const port = Number(process.argv[2])
const credentials = process.argv[3]
const out = process.env.ASSISTANT_TEST_OUTPUT
if (
  !Number.isInteger(port) ||
  port === 8080 ||
  !out ||
  !credentials ||
  resolve(out) !== dirname(resolve(credentials)) ||
  !process.env.DB_URL?.includes(':13318/competition_partner_test?')
)
  throw Error('Only run through DesktopLaunchFlow on the isolated instance')

const data = JSON.parse(await readFile(credentials, 'utf8'))
const server = await preview({
  configFile: false,
  root: resolve('frontend'),
  preview: {
    host: '127.0.0.1',
    port: 5182,
    strictPort: true,
    proxy: {
      '/api': { target: 'http://127.0.0.1:' + port, changeOrigin: false },
    },
  },
})
const browser = await chromium.launch({ channel: 'msedge', headless: true })
const page = await browser.newPage({ viewport: { width: 1280, height: 850 } })
page.setDefaultTimeout(10000)
const result = { status: 'RUNNING', checks: [] }
const requests = []
const pageErrors = []
page.on('request', (r) => requests.push([r.method(), new URL(r.url()).pathname]))
page.on('pageerror', (e) => pageErrors.push(e.name))
const base = 'http://127.0.0.1:5182'
try {
  await page.goto(base)
  await page.locator('.home-search').waitFor()
  const esports = process.env.ESPORTS_ENABLED === 'true'
  const features = await page.request.get(base + '/api/v1/features')
  assert.equal((await features.json()).data.esportsEnabled, esports)
  assert.equal(await page.locator('.home-domains a').count(), esports ? 6 : 5)
  assert.equal(await page.locator('.home-domains').getByText('电竞').count(), esports ? 1 : 0)
  await page.getByRole('link', { name: '体育竞技', exact: true }).click()
  await page.waitForURL(
    (u) => u.pathname === '/competitions' && u.searchParams.get('categoryCode') === 'SPORTS',
  )
  result.checks.push(esports ? '六领域入口与体育筛选' : '五领域入口与体育筛选')
  await page.goto(base)
  await page.getByRole('searchbox', { name: '赛事关键词' }).fill(' 合成赛事 ')
  await page.getByRole('button', { name: '搜索赛事' }).click()
  await page.waitForURL(
    (u) => u.pathname === '/competitions' && u.searchParams.get('q') === '合成赛事',
  )
  result.checks.push('首页搜索去除首尾空格并进入赛事页')
  await page.goto(base)
  await page.getByRole('link', { name: '我的经历' }).click()
  await page.getByRole('link', { name: '去登录', exact: true }).click()
  await page.locator('#email').fill(data.email)
  await page.locator('#password').fill(data.password)
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await page.waitForURL((u) => u.pathname === '/account/experiences')
  result.checks.push('登录成功返回原履历页')
  const rows = page.locator('.resume-list li')
  await rows.first().waitFor()
  assert.equal(await rows.count(), 2)
  assert.match(await rows.filter({ hasText: '合成私有经历' }).innerText(), /当前未公开/)
  assert.match(await rows.filter({ hasText: '合成自述' }).innerText(), /已公开所选字段/)
  assert.equal(requests.filter(([, p]) => p.endsWith('/me/experiences/statuses')).length, 1)
  assert.equal(requests.filter(([, p]) => p === '/api/v1/notifications').length, 0)
  result.checks.push('履历两种可见性一次查询且未预取通知正文')
  await page.locator('.notification-shortcut span').filter({ hasText: /^1$/ }).waitFor()
  await page.screenshot({ path: out + '/desktop-resume.png' })
  await rows.filter({ hasText: '合成自述' }).locator('a.resume-title').click()
  await page.waitForURL((u) => u.pathname === '/account/experiences/' + data.experience)
  await page.getByText('已公开所选字段', { exact: true }).waitFor()
  await page.getByText('本版材料未送审', { exact: true }).waitFor()
  result.checks.push('经历详情区分公开和本版材料状态')
  const totalLinks = await checkDetailGroups(page, 'nav[aria-label="经历管理"]', [
    '奖项与来源',
    '证明材料',
    '公开与授权',
  ])
  assert.equal(totalLinks, 7)
  result.checks.push('经历三个分组逐一访问七个子页，后退不隐藏或改变入口')
  await page.locator('.notification-shortcut').click()
  await page.getByRole('button', { name: '标为已读', exact: true }).click()
  await page.getByText('未读0条', { exact: true }).waitFor()
  await page.locator('.notification-shortcut span').waitFor({ state: 'hidden' })
  result.checks.push('未读角标从1变为0')
  await page.getByRole('link', { name: '查看相关事项' }).click()
  await page.getByText('合成验收说明', { exact: true }).waitFor()
  assert.equal(await page.getByText('合成私有申诉理由').count(), 0)
  result.checks.push('通知到结案结果可达且不泄露申诉理由')
  await page.goto(base + '/account/recommendations')
  await page.getByRole('button', { name: '按名称查找赛事' }).click()
  await page.getByRole('searchbox', { name: '赛事名称' }).fill('合成关联赛事')
  const searchResponse = page.waitForResponse(
    (r) =>
      new URL(r.url()).pathname === '/api/v1/competitions' &&
      new URL(r.url()).searchParams.get('q') === '合成关联赛事',
  )
  await page.getByRole('button', { name: '搜索', exact: true }).click()
  assert.equal((await searchResponse).status(), 200)
  assert.equal(await page.getByText('赛事读取失败', { exact: false }).count(), 0)
  result.checks.push('推荐筛选真实请求公开团队赛事')
  await page.keyboard.press('Escape')
  await page.getByRole('combobox', { name: '推荐领域' }).selectOption('SPORTS')
  await page.waitForURL((u) => u.searchParams.get('categoryCode') === 'SPORTS')
  await page.getByRole('combobox', { name: '推荐排序' }).selectOption('DEADLINE_ASC')
  await page.waitForURL((u) => u.searchParams.get('sort') === 'DEADLINE_ASC')
  await page.getByText('这个范围暂时没有公开招募的岗位', { exact: false }).waitFor()
  await page.getByRole('link', { name: '查看团队赛事', exact: true }).waitFor()
  await page.getByRole('link', { name: '匹配资料与授权', exact: true }).click()
  await page.waitForURL(
    (u) => u.pathname === '/account/matching-setup' && u.searchParams.get('area') === 'sports',
  )
  await page.getByRole('table', { name: '体育匹配资料与使用授权' }).waitFor()
  assert.equal(await page.locator('.setup tbody tr').count(), 6)
  assert.equal(await page.locator('.setup .problem').count(), 0)
  await page.getByRole('link', { name: '知识与创作', exact: true }).click()
  await page.getByRole('table', { name: '知识与创作匹配资料与使用授权' }).waitFor()
  assert.equal(await page.locator('.setup tbody tr').count(), 7)
  assert.equal(await page.locator('.setup .problem').count(), 0)
  if (esports) {
    await page.locator('.setup .tabs').getByRole('link', { name: '电竞', exact: true }).click()
    await page.getByRole('table', { name: '电竞匹配资料与使用授权' }).waitFor()
    assert.equal(await page.locator('.setup tbody tr').count(), 8)
    assert.equal(await page.locator('.setup .problem').count(), 0)
  }
  result.checks.push('推荐空结果区分可用岗位，资料检查按领域读取本人状态')
  const beforeHome = requests.length
  await page.goto(base)
  await page.locator('.workspace-strip a[href="/account/teams"]').waitFor()
  assert.equal(
    requests
      .slice(beforeHome)
      .some(([, p]) =>
        [
          '/api/v1/notifications',
          '/api/v1/me/team-invitations',
          '/api/v1/me/team-applications',
          '/api/v1/me/recommendations/positions',
        ].includes(p),
      ),
    false,
  )
  const look = page.locator('.peek')
  await look.locator('select').selectOption('SPORTS')
  await look.getByRole('button', { name: '查看推荐' }).click()
  await look.getByText('这个范围暂时没有公开岗位').waitFor()
  await look.getByRole('link', { name: '查看原因与筛选' }).click()
  await page.waitForURL(
    (u) =>
      u.pathname === '/account/recommendations' && u.searchParams.get('categoryCode') === 'SPORTS',
  )
  await page.locator('.empty-recommendations').waitFor()
  result.checks.push('首页本人计数及主动按领域读取推荐后返回同领域')
  assert.deepEqual(pageErrors, [])
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > innerWidth), false)
  result.checks.push('体育领域与截止排序、空结果、桌面无横向溢出')
  await checkPasswordFlow(browser, base, result.checks)
  result.status = 'PASSED'
} catch (error) {
  result.status = 'FAILED'
  result.reason = error.message.slice(0, 800)
  await page.screenshot({ path: out + '/desktop-failure.png' })
  process.exitCode = 1
} finally {
  await browser.close()
  await new Promise((done) => server.httpServer.close(done))
  await writeFile(out + '/desktop-result.json', JSON.stringify(result, null, 2))
}

// Integration-only: real Edge + real HTTP/MySQL, with an explicitly controlled model bean.
// Called by AssistantApiIT. Never uses or modifies the daily site's accounts/data.
import { preview } from '../frontend/node_modules/vite/dist/node/index.js'
import { chromium } from '../frontend/node_modules/playwright/index.mjs'
import { readFile, mkdir, writeFile } from 'node:fs/promises'
import { resolve } from 'node:path'
const port = Number(process.argv[2]), credentialsFile = process.argv[3]
if (!Number.isInteger(port) || !credentialsFile) throw Error('Only run through AssistantApiIT')
const output = process.env.ASSISTANT_TEST_OUTPUT
if (!output) throw Error('Missing isolated test output directory')
await mkdir(output, { recursive: true })
const server = await preview({ configFile: false, root: resolve('frontend'), preview: {
  host: '127.0.0.1', port: 5182, strictPort: true,
  proxy: { '/api': { target: `http://127.0.0.1:${port}`, changeOrigin: false } },
} })
// CI installs Playwright Chromium. Local checks keep using the installed Edge.
const browser = await chromium.launch({ channel: process.env.CI ? undefined : 'msedge', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
const result = { status: 'RUNNING', model: 'CONTROLLED_TEST_DOUBLE_NOT_DEEPSEEK', checks: [] }
function check(name, condition) { if (!condition) throw Error(name); result.checks.push(name) }
try {
  const credentials = JSON.parse(await readFile(credentialsFile, 'utf8'))
  await page.goto('http://127.0.0.1:5182')
  await page.getByRole('button', { name: '小助手', exact: true }).click()
  let panel = page.locator('.el-drawer')
  check('游客提示登录且无提问表单', (await panel.innerText()).includes('成年账号登录') && await panel.locator('textarea').count() === 0)
  await panel.getByRole('link', { name: '登录后开始对话' }).click()
  await page.locator('#email').fill(credentials.email); await page.locator('#password').fill(credentials.password)
  await page.getByRole('button', { name: '登录', exact: true }).click(); await page.waitForURL('**/account')
  await page.getByRole('button', { name: '小助手', exact: true }).click()
  panel = page.locator('.el-drawer')
  await panel.getByRole('button', { name: '怎么发布招募？', exact: true }).click()
  check('未确认外部处理时不能发送', await panel.getByRole('button', { name: '发送', exact: true }).isDisabled())
  await panel.getByRole('checkbox').check()
  const completed = page.waitForResponse(response => response.url().endsWith('/assistant/messages') && response.request().method() === 'POST')
  const refreshed = page.waitForResponse(response => response.url().endsWith('/assistant/status'))
  await panel.getByRole('button', { name: '发送', exact: true }).click()
  await panel.locator('.el-drawer__close-btn').click()
  const answerResponse = await completed
  if (answerResponse.status() !== 200) throw Error('Controlled backend did not return an answer')
  await refreshed
  check('关闭面板后晚到回答不会自动重开', !await panel.isVisible())
  await page.getByRole('button', { name: '小助手', exact: true }).click()
  await panel.getByText('受控模型答复：', { exact: false }).waitFor()
  check('浏览器通过真实后端展示受控模型回答', await panel.locator('.assistant-turn').count() === 2)
  check('模型脚本按文本展示而非执行', await page.evaluate(() => !window.injected) && await panel.locator('script').count() === 0)
  await panel.getByRole('link', { name: '寻找队伍', exact: true }).click(); await page.waitForURL('**/teams')
  check('站内跳转保留临时对话', await panel.locator('.assistant-turn').count() === 2)
  await panel.locator('.el-drawer__close-btn').click(); await page.getByRole('button', { name: '小助手', exact: true }).click()
  check('关闭再开保留临时对话', await panel.locator('.assistant-turn').count() === 2)
  await panel.getByRole('button', { name: '清空对话' }).click()
  check('主动清空移除对话', await panel.locator('.assistant-turn').count() === 0)
  // 仅在隔离实例下使用受控模型。入口及查询参数由实际后端生成。
  await panel.getByRole('textbox').fill('怎么填写体育资料？')
  await panel.getByRole('checkbox').check()
  await panel.getByRole('button', { name: '发送', exact: true }).click()
  const sport = panel.getByRole('link', { name: '体育资料', exact: true })
  await sport.waitFor()
  await sport.click()
  await page.waitForURL(url => url.pathname === '/account/matching-setup' && url.search === '?area=sports')
  const area = page.locator('nav[aria-label="匹配领域"] [aria-current="page"]')
  await area.waitFor()
  check('助手直达体育资料，保留当前领域', await area.innerText() === '体育')
  await panel.getByRole('link', { name: '体育岗位推荐', exact: true }).click()
  await page.waitForURL(url => url.pathname === '/account/recommendations' && url.search === '?categoryCode=SPORTS')
  const selectedCategory = page.locator('select[aria-label="推荐领域"]')
  await selectedCategory.waitFor()
  check('助手推荐入口保留体育筛选', await selectedCategory.inputValue() === 'SPORTS')
  await page.reload(); await page.getByRole('button', { name: '小助手', exact: true }).click()
  check('刷新清空记录和确认状态', await panel.locator('.assistant-turn').count() === 0 && !await panel.getByRole('checkbox').isChecked())
  // Wait for the drawer transition, not just for its DOM nodes to exist.
  await page.waitForFunction(() => {
    const rect = document.querySelector('.el-drawer')?.getBoundingClientRect()
    return rect && rect.width >= 400 && rect.left >= 0 && rect.left < innerWidth - 400 && rect.right <= innerWidth + 1
  })
  check('展开后的右侧面板完整位于桌面视口内', await panel.isVisible())
  await page.screenshot({ path: output + '/assistant-1440.png', fullPage: false })
  await page.setViewportSize({ width: 1280, height: 900 })
  check('1280桌面无横向溢出', await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
  await page.keyboard.press('Escape')
  await page.getByRole('button', { name: '退出', exact: true }).click(); await page.waitForURL('**/login')
  await page.getByRole('button', { name: '小助手', exact: true }).click()
  check('退出后不保留账号对话', (await panel.innerText()).includes('成年账号登录') && await panel.locator('textarea').count() === 0)
  result.status = 'PASSED'
} catch (error) {
  result.status = 'FAILED'; result.reason = error.message
  await page.screenshot({ path: output + '/failure.png', fullPage: true })
} finally {
  await browser.close(); await new Promise(r => server.httpServer.close(r))
  await writeFile(output + '/browser-result.json', JSON.stringify(result, null, 2))
}
console.log(JSON.stringify(result)); if (result.status !== 'PASSED') process.exitCode = 1

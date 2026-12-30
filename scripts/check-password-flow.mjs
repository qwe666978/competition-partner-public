// 仅由隔离桌面流程调用。恢复码只经过内存，不写测试报告、截图或日志。
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'

export async function checkPasswordFlow(browser, base, checks) {
  assert.equal(base, 'http://127.0.0.1:5182')
  assert.ok(process.env.DB_URL?.includes(':13318/competition_partner_test?'))
  const email = 'password-' + randomUUID() + '@example.invalid'
  const page = await browser.newPage()
  page.setDefaultTimeout(10000)
  const errors = []
  page.on('pageerror', (err) => errors.push(err.name))
  const click = (name) => page.getByRole('button', { name, exact: true }).click()
  const login = async (password) => {
    await page.locator('#email').fill(email)
    await page.locator('#password').fill(password)
    await click('登录')
    await page.waitForURL((u) => u.pathname === '/account')
  }
  const changed = (u) => u.pathname === '/login' && u.searchParams.get('passwordChanged') === '1'
  const hint = '至少 6 个字符，可用纯数字、纯字母、纯符号或任意组合'
  try {
    await page.goto(base + '/register')
    await page.getByText(hint).waitFor()
    await page.locator('#nickname').fill('合成密码边界测试')
    await page.locator('#email').fill(email)
    await page.locator('.age-confirmation').getByText(/已满/).click()
    await page.locator('#password').fill('08415')
    await click('创建账号')
    await page.locator('#password-error').filter({ hasText: '至少 6 个字符' }).waitFor()
    await page.locator('#password').fill('084157')
    await click('创建账号')
    await page.waitForURL((u) => u.pathname === '/login' && u.searchParams.get('registered') === '1')
    await login('084157')
    checks.push('注册拒绝五位，含前导零的六位纯数字可注册和登录')

    await page.goto(base + '/account/security')
    await page.getByText(hint).waitFor()
    await page.locator('#security-current-password').fill('084157')
    await page.locator('#security-new-password').fill('abCdef')
    await page.locator('#security-confirm-password').fill('abCdef')
    await click('修改密码并退出登录')
    await page.waitForURL(changed)
    await login('abCdef')
    checks.push('改为六位纯字母后退出，重新登录成功')

    await page.goto(base + '/account/security/recovery')
    await page.locator('input[autocomplete=current-password]').fill('abCdef')
    await page.getByRole('checkbox', { name: /我已核对并确认生成新恢复码/ }).check()
    await click('生成新恢复码')
    const code = await page.locator('code.secret').innerText()
    assert.equal(code.length, 48)
    await click('退出')
    await page.waitForURL((u) => u.pathname === '/login' || u.pathname === '/')
    await page.goto(base + '/forgot-password')
    await page.getByText(hint).waitFor()
    await page.locator('input[type=email]').fill(email)
    await page.locator('input[autocomplete=one-time-code]').fill(code)
    const fields = page.locator('input[autocomplete=new-password]')
    await fields.first().fill('!@#$%^')
    await fields.last().fill('!@#$%^')
    await click('重设密码')
    await page.waitForURL(changed)
    await login('!@#$%^')
    checks.push('本人使用一次性恢复码重设为六位纯符号并登录')

    await page.goto(base + '/account/security')
    await page.locator('#security-current-password').fill('!@#$%^')
    await page.locator('#security-new-password').fill('r7_P@2')
    await page.locator('#security-confirm-password').fill('r7_P@2')
    await click('修改密码并退出登录')
    await page.waitForURL(changed)
    await login('r7_P@2')
    assert.deepEqual(errors, [])
    checks.push('六位混合密码改密与登录，页面无脚本异常')
  } finally {
    await page.close()
  }
}

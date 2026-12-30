import { expect, type Page } from '@playwright/test'

// Follow the same grouped menu as the user, including when it was already expanded.
export async function openAccountSetting(page: Page, section: string, name: string) {
  const menu = page.getByRole('navigation', { name: '资料导航' })
  if (!(await menu.isVisible())) {
    await page
      .locator('summary')
      .filter({ hasText: /^相关资料与隐私设置$/ })
      .click()
  }
  const group = menu.getByRole('button', { name: section, exact: true })
  await group.click()
  await expect(group).toHaveAttribute('aria-pressed', 'true')
  await menu.getByRole('link', { name, exact: true }).click()
  await expect(menu.getByRole('link', { name, exact: true })).toHaveAttribute(
    'aria-current',
    'page',
  )
}

export async function openTeamRequirement(page: Page, name: string) {
  const menu = page.getByRole('navigation', { name: '团队和岗位设置' })
  if (!(await menu.isVisible())) {
    await page
      .locator('summary')
      .filter({ hasText: /^合作资料与岗位要求$/ })
      .click()
  }
  await menu.getByRole('link', { name, exact: true }).click()
}

export async function openTeamMenu(
  page: Page,
  section: '招募与成员' | '团队状态与交接' | '核对赛事来源、岗位变动和已有提交',
) {
  const title = page.locator('summary').filter({ hasText: section })
  const panel = page.locator('details').filter({ has: title })
  if ((await panel.getAttribute('open')) === null) await title.click()
  await expect(panel).toHaveJSProperty('open', true)
}

export async function openAccountModule(page: Page, name: string) {
  const menu = page.getByRole('navigation', { name: '个人中心导航' })
  await menu.getByRole('link', { name, exact: true }).click()
}

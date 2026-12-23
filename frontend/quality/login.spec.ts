import { expect, test } from '@playwright/test'
import AxeBuilder from '@axe-core/playwright'
import { writeFileSync } from 'node:fs'

test.beforeEach(async ({ page }) => {
  await page.route('**/api/**', route => route.fulfill({ status: 401 }))
})

test('Compatibility and keyboard access', async ({ page }) => {
  await page.goto('/')
  const username = page.getByLabel('Username')
  await username.focus()
  await page.keyboard.press('Tab')
  await expect(page.locator('#password')).toBeFocused()
  for (const width of [320, 768, 1440]) {
    await page.setViewportSize({ width, height: 900 })
    await expect(page.getByRole('button', { name: 'Sign in', exact: true })).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  }
})

test('Accessibility on sign-in', async ({ page }) => {
  await page.goto('/')
  await expect(page.locator('#username')).toBeVisible()
  const { violations } = await new AxeBuilder({ page }).analyze()
  expect(violations.filter(v => v.impact === 'critical').map(v => v.id)).toEqual([])
})

test('Performance on sign-in', async ({ page, browserName }) => {
  if (browserName !== 'chromium') {
    await page.goto('/')
    await expect(page.locator('#username')).toBeVisible({ timeout: 2500 })
    return
  }
  await page.addInitScript(() => {
    const scores = { lcp: 0, cls: 0 }
    Object.assign(window, { scores })
    new PerformanceObserver(list => {
      for (const e of list.getEntries()) scores.lcp = e.startTime
    }).observe({ type: 'largest-contentful-paint', buffered: true })
    new PerformanceObserver(list => {
      for (const e of list.getEntries()) {
        const shift = e as PerformanceEntry & { hadRecentInput: boolean, value: number }
        if (!shift.hadRecentInput) scores.cls += shift.value
      }
    }).observe({ type: 'layout-shift', buffered: true })
  })
  await page.goto('/')
  await expect(page.locator('#username')).toBeVisible()
  await page.waitForLoadState('networkidle')
  await expect.poll(() => page.evaluate('window.scores.lcp')).toBeGreaterThan(0)
  const scores = await page.evaluate<{ lcp: number, cls: number }>('window.scores')
  writeFileSync('playwright-report/vitals.json', JSON.stringify(scores))
  expect(scores.lcp).toBeLessThan(2500)
  expect(scores.cls).toBeLessThan(0.1)
})

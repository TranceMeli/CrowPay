import { execFileSync } from 'node:child_process'
import { resolve } from 'node:path'
import { expect, test, type Page } from '@playwright/test'

const description = 'MVP acceptance cancellation'
const evidence = resolve(process.env.CROWPAY_SCREENSHOT_DIR ?? '../docs/screenshots')
const seed = resolve('../backend/backend/src/main/resources/db/demo/V999999__seed_isolated_demo.sql')

function database(...args: string[]) {
  const { CROWPAY_E2E_DB: name, CROWPAY_E2E_PSQL: psql, CROWPAY_API_PORT: port } = process.env
  if (!name || !/^crowpay_e2e_[0-9a-f]{32}$/.test(name) || !psql || !port) {
    throw new Error('Run acceptance with scripts/test-e2e.ps1 -MvpAcceptance.')
  }
  return execFileSync(psql, ['-X', '-v', 'ON_ERROR_STOP=1', '-h', 'localhost', '-U', 'postgres', '-d', name, ...args],
    { encoding: 'utf8' }).trim()
}

async function open(page: Page, destination: string) {
  await page.getByRole('navigation', { name: 'Main navigation' })
    .getByRole('button', { name: destination, exact: true }).click()
}

async function signIn(page: Page, username: string) {
  await page.goto('/')
  await page.getByLabel('Username', { exact: true }).fill(username)
  await page.getByLabel('Password', { exact: true }).fill('CrowPayDemo!2026')
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Your wallet' })).toBeVisible()
}

async function capture(page: Page, view: string) {
  await page.screenshot({ path: resolve(evidence, `mvp-acceptance-${view}.png`), fullPage: true, animations: 'disabled' })
}

test('accepts the simulated customer, merchant, and admin journey @mvp-acceptance', async ({ browser, baseURL }) => {
  database('-f', seed)
  const [customer, merchant, recipient, admin] = await Promise.all(
    Array.from({ length: 4 }, () => browser.newPage({ baseURL, viewport: { width: 1440, height: 1000 } })),
  )

  await signIn(customer, 'demo-alex')
  const personalWallet = customer.getByRole('region', { name: 'Personal wallet' })
  await expect(personalWallet).toContainText('€75.00')
  const startingViewport = customer.viewportSize()!
  for (const [view, width, height] of [['desktop', 1440, 900], ['tablet', 768, 1024], ['mobile', 390, 844]] as const) {
    await customer.setViewportSize({ width, height })
    await expect(customer.getByRole('button', { name: 'View payment requests' })).toBeVisible()
    expect(await customer.evaluate('document.documentElement.scrollWidth <= window.innerWidth')).toBe(true)
    await customer.screenshot({ path: resolve(evidence, `everyday-${view}.png`), animations: 'disabled' })
  }
  await customer.setViewportSize(startingViewport)
  await customer.getByText('Redeem a voucher', { exact: true }).click()
  const code = customer.getByLabel('Voucher code', { exact: true })
  const redeem = customer.getByRole('button', { name: 'Redeem voucher' })
  await code.fill('CrowPayDemo-TopUp-00000000000001')
  await redeem.click()
  await expect(personalWallet).toContainText('€85.00')
  await code.fill('CrowPayDemo-LoopM-00000000000001')
  await redeem.click()
  await expect(customer.getByRole('status')).toContainText('25.00 EUR added for Loop Meadow')
  await expect(personalWallet).toContainText('€85.00')

  await open(customer, 'Send money')
  await customer.getByLabel('Recipient username or CrowPay ID').fill('demo-sam')
  await customer.getByLabel('Amount (EUR)', { exact: true }).fill('10.00')
  await customer.getByRole('button', { name: 'Review transfer' }).click()
  await customer.getByRole('button', { name: 'Send €10.00', exact: true }).click()
  await expect(customer.getByRole('heading', { name: '€10.00 sent' })).toBeVisible()
  await signIn(recipient, 'demo-sam')
  await expect(recipient.getByRole('region', { name: 'Personal wallet' })).toContainText('€30.00')

  await open(customer, 'Payment requests')
  await customer.getByRole('button', { name: 'Review request' }).click()
  await customer.getByRole('button', { name: 'Pay €30.00', exact: true }).click()
  await expect(customer.getByRole('status')).toContainText('Paid 30.00 EUR to Loop Meadow')
  await expect(customer.locator('.payment-reference')).toContainText('€30.00')
  await expect(customer.locator('.payment-reference')).toContainText('€0.00')
  const paymentId = await customer.locator('.payment-reference code').innerText()
  await expect(customer.getByRole('listitem').filter({ hasText: 'Loop Meadow monthly pass' })).toContainText('Completed')

  await signIn(merchant, 'demo-loop')
  await open(merchant, 'Payment requests')
  const customerId = database('-Atc', "select payflow_id from app_user where username = 'demo-alex'")
  await merchant.getByLabel('Customer CrowPay ID').fill(customerId)
  await merchant.getByLabel('Requested amount (EUR)').fill('8.00')
  await merchant.getByLabel('Description').fill(description)
  await merchant.getByRole('button', { name: 'Send payment request' }).click()
  const sentRequest = merchant.getByRole('listitem').filter({ hasText: description })
  await expect(sentRequest).toContainText('Pending')
  await sentRequest.getByRole('button', { name: 'Cancel request' }).click()
  await merchant.getByRole('button', { name: 'Confirm cancellation' }).click()
  await expect(sentRequest.getByText('Cancelled', { exact: true })).toBeVisible()
  await capture(merchant, 'requests')
  await customer.getByRole('button', { name: 'Refresh incoming requests' }).click()
  const cancelled = customer.getByRole('listitem').filter({ hasText: description })
  await expect(cancelled).toContainText('Cancelled')
  await expect(cancelled.getByRole('button')).toHaveCount(0)
  expect(database('-Atc', `select count(*) from merchant_payment_request r
    where r.description = '${description}' and r.cancelled_at is not null and r.payment_id is null
      and not exists (select 1 from merchant_payment p where p.request_id = r.id)`)).toBe('1')

  await open(customer, 'Wallet')
  await expect(personalWallet).toContainText('€75.00')
  const credit = customer.getByRole('region', { name: 'Merchant balances' }).getByRole('listitem')
  await expect(credit).toContainText('Loop Meadow')
  await expect(credit).toContainText('€20.00')
  await capture(customer, 'wallet')
  await customer.getByRole('region', { name: 'Send again' }).getByRole('button', { name: /demo-sam/ }).click()
  await expect(customer.getByLabel('Recipient username or CrowPay ID')).toHaveValue('demo-sam')
  await expect(customer.getByLabel('Amount (EUR)', { exact: true })).toHaveValue('')
  await open(customer, 'Activity')
  const personalHistory = customer.getByRole('list', { name: 'Personal transactions' })
  await expect(personalHistory.getByRole('listitem')).toHaveCount(4)
  await expect(personalHistory).not.toContainText(description)
  const paymentRow = personalHistory.getByRole('listitem').filter({ hasText: 'Merchant payment' })
  await paymentRow.locator('summary').click()
  await expect(paymentRow).toContainText('Loop Meadow monthly pass')
  await expect(paymentRow).toContainText(paymentId)
  await expect(paymentRow).toContainText('Paid from merchant credit')
  await capture(customer, 'activity')

  await open(merchant, 'Merchant')
  const bankCard = merchant.getByRole('region', { name: 'Demo bank card' })
  const accountHolder = bankCard.getByText('Account holder', { exact: true }).locator('..').locator('dd')
  await merchant.getByLabel('Account holder', { exact: true }).fill(await accountHolder.innerText())
  await merchant.getByLabel('Demo IBAN', { exact: true }).fill(await bankCard.locator('code').innerText())
  const [verification] = await Promise.all([
    merchant.waitForResponse(response => response.url().endsWith('/payout-account/verification'), { timeout: 10000 }),
    merchant.getByRole('button', { name: 'Generate test verification code' }).click(),
  ])
  expect(verification.status()).toBe(201)
  const verificationCode = merchant.getByText('Simulated verification code', { exact: false }).locator('code')
  await expect(verificationCode).toBeVisible()
  await merchant.getByLabel('Test verification code').fill(await verificationCode.innerText())
  await merchant.getByRole('button', { name: 'Verify demo account' }).click()
  await expect(merchant.getByText('Payout', { exact: true })).toHaveAttribute('aria-current', 'step')
  await merchant.getByLabel('Payout amount (EUR)').fill('12.00')
  await merchant.getByRole('button', { name: 'Simulate payout' }).click()
  await expect(merchant.getByRole('status').filter({ hasText: 'Simulated payout' })).toContainText('€12.00')
  await expect(merchant.getByText('€18.00', { exact: true })).toBeVisible()
  await merchant.getByText('Transaction history', { exact: true }).click()
  const companyHistory = merchant.getByRole('list', { name: 'Company transactions' })
  await expect(companyHistory.getByRole('listitem')).toHaveCount(2)
  const sale = companyHistory.getByRole('listitem').filter({ hasText: '+€30.00' })
  await sale.locator('summary').click()
  await expect(sale).toContainText(paymentId)
  await expect(companyHistory).toContainText('−€12.00')
  await capture(merchant, 'company')

  await signIn(admin, 'demo-admin')
  await open(admin, 'Administration')
  await admin.getByText('Ledger reconciliation', { exact: true }).click()
  await admin.getByRole('button', { name: 'Run ledger check' }).click()
  const totals = admin.locator('.reconciliation-status')
  await expect(totals).toHaveText('All stored balances match the ledger.')
  await capture(admin, 'ledger')
})

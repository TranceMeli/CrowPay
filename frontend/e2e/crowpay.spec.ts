import { execFileSync } from 'node:child_process'
import { readFile } from 'node:fs/promises'
import { join } from 'node:path'
import { test, expect, type APIRequestContext, type Page } from '@playwright/test'

const password = 'CrowPay test password only'
const newPassword = 'CrowPay replacement password only'
const api = '/api/v1'

test.beforeAll(() => {
  if (!/^crowpay_e2e_[0-9a-f]{32}$/.test(process.env.CROWPAY_E2E_DB ?? '') ||
      !process.env.CROWPAY_API_PORT || !process.env.CROWPAY_E2E_MAIL) {
    throw new Error('Start the browser suite with scripts/test-e2e.ps1 and a disposable database.')
  }
})

async function signIn(page: Page, name: string, secret = password) {
  await page.goto('/')
  await page.getByLabel('Username', { exact: true }).fill(name)
  await page.getByLabel('Password', { exact: true }).fill(secret)
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Your wallet' })).toBeVisible()
}

async function navigate(page: Page, label: string) {
  await page.getByRole('navigation', { name: 'Main navigation' }).getByRole('button', { name: label, exact: true }).click()
}

async function register(request: APIRequestContext, name: string) {
  const response = await request.post(api + '/auth/register', {
    data: { username: name, email: name + '@example.test', password },
  })
  expect(response.status()).toBe(201)
  return (await response.json()).payflowId as string
}

async function bearer(request: APIRequestContext, username: string) {
  const csrf = await (await request.get(api + '/auth/csrf')).json()
  const login = await request.post(api + '/auth/login', {
    headers: { [csrf.headerName]: csrf.token }, data: { username, password },
  })
  expect(login.status()).toBe(200)
  return { Authorization: 'Bearer ' + (await login.json()).accessToken }
}

test('registers, verifies, changes, and recovers a password in the browser', async ({ page }) => {
  await page.goto('/')
  const footer = page.getByRole('contentinfo').getByRole('navigation', { name: 'Footer navigation' })
  for (const width of [1440, 768, 320]) {
    await page.setViewportSize({ width, height: 900 })
    await expect(footer.getByRole('link', { name: 'Legal notice' })).toBeVisible()
    await expect(footer.getByRole('link', { name: 'Cookie settings' })).toHaveAttribute('href', '/privacy.html#cookies')
    expect(await page.evaluate('document.documentElement.scrollWidth <= window.innerWidth')).toBe(true)
  }
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.getByRole('button', { name: 'Create account', exact: true }).click()
  await page.getByLabel('Username', { exact: true }).fill('BrowserSecurity')
  await page.getByLabel('Email address').fill('BrowserSecurity@example.test')
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByRole('button', { name: 'Create account', exact: true }).click()
  await expect(page.getByRole('status')).toContainText('Account created')
  await signIn(page, 'BrowserSecurity')
  await navigate(page, 'Account')
  const accountId = await page.locator('dt').filter({ hasText: /^CrowPay ID$/ }).locator('..').locator('dd').innerText()
  await page.getByText('Verify email address', { exact: true }).click()
  await page.getByRole('button', { name: 'Request verification code' }).click()
  const code = await page.getByRole('status').locator('code').innerText()
  await page.getByLabel('Verification code', { exact: true }).fill(code)
  await page.getByRole('button', { name: 'Verify email', exact: true }).click()
  await expect(page.getByRole('status')).toContainText('Email address verified')
  await page.locator('summary').filter({ hasText: /^Change password$/ }).click()
  await page.getByLabel('Current password').fill(password)
  await page.getByLabel('New password').fill(newPassword)
  await page.getByRole('button', { name: 'Change password', exact: true }).click()
  await expect(page.getByRole('status')).toContainText('Password changed')
  await signIn(page, 'BrowserSecurity', newPassword)
  await page.getByRole('button', { name: 'Sign out' }).click()
  await page.getByRole('button', { name: 'Forgot password?' }).click()
  await page.getByLabel('Email address').fill('BrowserSecurity@example.test')
  await page.getByRole('button', { name: 'Request recovery code' }).click()
  await expect(page.getByRole('status')).toContainText('local test mailbox')
  const recoveryCode = await readFile(join(process.env.CROWPAY_E2E_MAIL!, accountId + '.txt'), 'utf8')
  await page.getByLabel('Recovery code').fill(recoveryCode.trim())
  await page.getByLabel('New password').fill(password)
  await page.getByRole('button', { name: 'Reset password', exact: true }).click()
  await expect(page.getByRole('status')).toContainText('Password reset')
  await signIn(page, 'BrowserSecurity')
})

test('reviews a merchant, pays a request once, and blocks the buyer', async ({ browser, request, baseURL }) => {
  const adminId = await register(request, 'BrowserAdmin')
  const buyerId = await register(request, 'BrowserBuyer')
  await register(request, 'BrowserSeller')
  if (!/^[0-9a-f-]{36}$/i.test(adminId)) throw new Error('Invalid test account ID.')
  execFileSync(process.env.CROWPAY_E2E_PSQL!, ['-X', '-v', 'ON_ERROR_STOP=1', '-h', 'localhost',
    '-U', 'postgres', '-d', process.env.CROWPAY_E2E_DB!, '-c',
    `update app_user set role='ADMIN' where payflow_id='${adminId}'`])
  const sellerAuth = await bearer(request, 'BrowserSeller')
  const operator = await browser.newPage({ baseURL })
  const seller = await browser.newPage({ baseURL })
  const buyer = await browser.newPage({ baseURL })
  try {
    await signIn(seller, 'BrowserSeller')
    await navigate(seller, 'Merchant')
    const merchantArea = seller.getByRole('region', { name: 'Merchant area' })
    await expect(seller).toHaveURL(/\/merchant$/)
    await seller.getByRole('button', { name: 'Submit application' }).click()
    await expect(seller.getByRole('alert')).toContainText('Enter a company name')
    await seller.getByLabel('Company name').fill('Browser Loop Meadow')
    await seller.getByRole('button', { name: 'Submit application' }).click()
    await expect(seller.getByText('Pending review', { exact: true })).toBeVisible()
    expect((await request.get(api + '/merchants/me/overview', { headers: sellerAuth })).status()).toBe(403)
    await signIn(operator, 'BrowserAdmin')
    await navigate(operator, 'Administration')
    await operator.getByLabel('Records').selectOption('MERCHANTS')
    const company = operator.getByRole('listitem').filter({ hasText: 'Browser Loop Meadow' })
    await company.getByRole('button', { name: 'Approve', exact: true }).click()
    await expect(company).toContainText('APPROVED')
    await seller.getByRole('button', { name: 'Refresh merchant status' }).click()
    await expect(seller.getByText('Approved', { exact: true })).toBeVisible()
    await expect(merchantArea.getByText('€0.00', { exact: true })).toHaveCount(2)
    await navigate(seller, 'Payment requests')
    await seller.getByLabel('Customer CrowPay ID').fill(buyerId)
    await seller.getByLabel('Requested amount (EUR)').fill('5.00')
    await seller.getByLabel('Description').fill('Browser purchase')
    await seller.getByRole('button', { name: 'Send payment request' }).click()
    const sent = seller.getByRole('listitem').filter({ hasText: 'Browser purchase' })
    await expect(sent).toContainText('Pending')
    await signIn(buyer, 'BrowserBuyer')
    const originalViewport = buyer.viewportSize()!
    for (const width of [1440, 768, 320]) {
      await buyer.setViewportSize({ width, height: 900 })
      await expect(buyer.getByRole('button', { name: 'Add money' })).toBeVisible()
      await expect(buyer.getByRole('button', { name: 'Hide balances' })).toBeVisible()
      expect(await buyer.evaluate('document.documentElement.scrollWidth <= window.innerWidth')).toBe(true)
    }
    await buyer.getByRole('button', { name: 'Hide balances' }).click()
    await expect(buyer.getByRole('region', { name: 'Personal wallet' })).toContainText('••••••')
    await buyer.getByRole('button', { name: 'Show balances' }).click()
    await expect(buyer.getByRole('region', { name: 'Open payment requests' })).toContainText('Browser Loop Meadow')
    expect(await buyer.evaluate('document.documentElement.scrollWidth <= window.innerWidth')).toBe(true)
    await buyer.setViewportSize(originalViewport)
    await navigate(buyer, 'Payment requests')
    await buyer.getByRole('button', { name: 'Review request' }).click()
    await expect(buyer.getByText('Your last loaded balances may not cover this payment.')).toBeVisible()
    await buyer.getByRole('button', { name: 'Pay €5.00', exact: true }).click()
    await expect(buyer.getByRole('alert')).toContainText('insufficient')
    const adminAuth = await bearer(request, 'BrowserAdmin')
    const issuance = await request.post(api + '/admin/vouchers', {
      headers: adminAuth, data: { amount: 10, quantity: 1, validDays: 30 },
    })
    expect(issuance.status()).toBe(201)
    const [voucher] = await issuance.json()
    await navigate(buyer, 'Wallet')
    await buyer.getByText('Redeem a voucher', { exact: true }).click()
    await buyer.getByLabel('Voucher code').fill(voucher.code)
    await buyer.getByRole('button', { name: 'Redeem voucher' }).click()
    await expect(buyer.getByRole('status')).toContainText('Voucher redeemed')
    await navigate(buyer, 'Payment requests')
    await expect(buyer.getByText('Estimated personal balance after payment')).toContainText('€5.00')
    await buyer.getByRole('button', { name: 'Pay €5.00', exact: true }).click()
    await expect(buyer.getByRole('status')).toContainText('Paid 5.00 EUR')
    await expect(buyer.getByText('Personal wallet paid', { exact: true })).toBeVisible()
    const buyerAuth = await bearer(request, 'BrowserBuyer')
    const pending = await request.post(api + '/merchant-payment-requests', {
      headers: sellerAuth, data: { customerId: buyerId, amount: 1, description: 'Concurrent test purchase' },
    })
    expect(pending.status()).toBe(201)
    const { id } = await pending.json()
    const confirmations = await Promise.all([1, 2].map(() => request.post(
      api + '/merchant-payment-requests/' + id + '/confirm', { headers: buyerAuth },
    )))
    expect(confirmations.map(response => response.status())).toEqual([200, 200])
    expect(await confirmations[0].json()).toEqual(await confirmations[1].json())
    await seller.getByRole('button', { name: 'Refresh sent requests' }).click()
    await expect(sent).toContainText('Completed')
    const completedCancellation = await request.post(api + '/merchant-payment-requests/' + id + '/cancel', { headers: sellerAuth })
    expect(completedCancellation.status()).toBe(409)
    expect(await completedCancellation.json()).toMatchObject({ code: 'REQUEST_COMPLETED' })
    await navigate(seller, 'Merchant')
    await expect(merchantArea.getByText('€6.00', { exact: true })).toHaveCount(2)
    await seller.goBack()
    await expect(seller).toHaveURL(/\/requests$/)
    await expect(seller.getByRole('heading', { name: 'Payment requests', level: 1, exact: true })).toBeVisible()
    await seller.goForward()
    await expect(seller).toHaveURL(/\/merchant$/)
    await seller.reload()
    await expect(seller.getByRole('heading', { name: 'Merchant area' })).toBeVisible()
    await expect(merchantArea.getByText('€6.00', { exact: true })).toHaveCount(2)
    const payoutPath = api + '/merchants/me/payouts'
    const payoutStart = { requestId: '539a9270-ea11-48ec-ac3e-83c3410e7e31', amount: '1.00' }
    expect((await request.post(payoutPath, { headers: buyerAuth, data: payoutStart })).status()).toBe(403)
    expect((await request.post(payoutPath, { headers: sellerAuth, data: payoutStart })).status()).toBe(409)
    const bankCard = seller.getByRole('region', { name: 'Demo bank card' })
    await expect(bankCard).toContainText('CrowPay Demo Merchant')
    const sellerViewport = seller.viewportSize()!
    await seller.setViewportSize({ width: 320, height: 900 })
    expect(await seller.evaluate('document.documentElement.scrollWidth <= window.innerWidth')).toBe(true)
    await seller.setViewportSize(sellerViewport)
    await expect(bankCard).toContainText('DE00 0000 0000 0000 0000 00')
    const verifyCardPath = api + '/merchants/me/payout-account/verification'
    expect((await request.post(verifyCardPath, {
      headers: sellerAuth, data: { accountHolder: 'Example Merchant', iban: 'DE00 0000 0000 0000 0000 00' },
    })).status()).toBe(400)
    await seller.getByLabel('Account holder', { exact: true }).fill('CrowPay Demo Merchant')
    await seller.getByLabel('Demo IBAN', { exact: true }).fill('DE01 0000 0000 0000 0000 00')
    await seller.getByRole('button', { name: 'Generate test verification code' }).click()
    await expect(seller.getByRole('alert')).toContainText('exactly as shown on the demo card')
    await seller.getByLabel('Demo IBAN', { exact: true }).fill('DE00 0000 0000 0000 0000 00')
    await seller.getByRole('button', { name: 'Generate test verification code' }).click()
    const testCode = await seller.getByText('Simulated verification code', { exact: false }).locator('code').innerText()
    await expect(seller.getByLabel('Account holder', { exact: true })).toBeHidden()
    await expect(seller.getByText('Verification', { exact: true })).toHaveAttribute('aria-current', 'step')
    await seller.getByLabel('Test verification code').fill(testCode)
    await seller.getByRole('button', { name: 'Verify demo account' }).click()
    await expect(seller.getByText('Verified', { exact: true })).toBeVisible()
    await seller.getByLabel('Payout amount (EUR)').fill('7.00')
    await seller.getByRole('button', { name: 'Simulate payout' }).click()
    await expect(seller.getByRole('alert')).toContainText('The payout could not be booked')
    await seller.getByLabel('Payout amount (EUR)').fill('2.00')
    await seller.getByRole('button', { name: 'Simulate payout' }).click()
    await expect(seller.getByRole('status').filter({ hasText: 'Simulated payout' })).toContainText('€2.00')
    await expect(merchantArea.getByText('€4.00', { exact: true })).toBeVisible()
    const payouts = await Promise.all([1, 2].map(() => request.post(payoutPath, { headers: sellerAuth, data: payoutStart })))
    expect(payouts.map(response => response.status())).toEqual([200, 200])
    expect(await payouts[0].json()).toEqual(await payouts[1].json())
    const summary = await request.get(api + '/merchants/me/overview', { headers: sellerAuth })
    expect(await summary.json()).toMatchObject({ balance: '3.00', turnover: '6.00' })
    const historyPath = api + '/merchants/me/transactions'
    expect((await request.get(historyPath, { headers: buyerAuth })).status()).toBe(403)
    expect((await request.get(historyPath + '?from=2026-02-02&to=2026-02-01', { headers: sellerAuth })).status()).toBe(400)
    const payoutHistory = await request.get(historyPath + '?kind=PAYOUT', { headers: sellerAuth })
    expect(payoutHistory.status()).toBe(200)
    expect(payoutHistory.headers()['cache-control']).toBe('no-store')
    const { entries: payoutEntries } = await payoutHistory.json()
    expect(payoutEntries).toHaveLength(2)
    const payoutReceipt = await payouts[0].json()
    expect(payoutEntries).toEqual(expect.arrayContaining([
      expect.objectContaining({ kind: 'PAYOUT', reference: payoutReceipt.postingId, amount: '1.00' }),
    ]))
    const payoutDate = payoutEntries[0].createdAt.slice(0, 10)
    const dailyHistory = await request.get(historyPath + `?kind=PAYOUT&from=${payoutDate}&to=${payoutDate}`, { headers: sellerAuth })
    expect((await dailyHistory.json()).entries).toEqual(payoutEntries.filter((entry: { createdAt: string }) =>
      entry.createdAt.startsWith(payoutDate)))
    await seller.getByText('Transaction history', { exact: true }).click()
    const companyHistory = seller.getByRole('list', { name: 'Company transactions' })
    await expect(companyHistory.getByRole('listitem')).toHaveCount(4)
    await seller.getByLabel('Transaction type').selectOption('PAYOUT')
    await seller.getByRole('button', { name: 'Apply filters' }).click()
    await expect(companyHistory.getByRole('listitem')).toHaveCount(2)
    const payoutRow = companyHistory.getByRole('listitem').filter({ hasText: '−€1.00' })
    await payoutRow.locator('summary').click()
    await expect(payoutRow.getByText(payoutReceipt.postingId, { exact: true })).toBeVisible()
    await seller.getByRole('button', { name: 'Clear filters' }).click()
    await expect(companyHistory.getByRole('listitem')).toHaveCount(4)
    const wallet = await request.get(api + '/wallet', { headers: buyerAuth })
    expect((await request.get(api + '/merchants/me/overview', { headers: buyerAuth })).status()).toBe(403)
    expect((await wallet.json()).balance).toBe('4.00')
    await navigate(buyer, 'Send money')
    await buyer.getByLabel('Recipient username or CrowPay ID').fill('BrowserSeller')
    await buyer.getByLabel('Amount (EUR)', { exact: true }).fill('1.00')
    await buyer.getByRole('button', { name: 'Review transfer' }).click()
    await expect(buyer.getByRole('region', { name: 'Review transfer' })).toContainText('BrowserSeller')
    await buyer.getByRole('button', { name: 'Send €1.00', exact: true }).click()
    await expect(buyer.getByRole('heading', { name: '€1.00 sent' })).toBeVisible()
    const simulatedPurchase = api + '/vouchers/simulated-purchases'
    expect((await request.post(simulatedPurchase, {
      headers: adminAuth, data: { amount: 10, kind: 'TOP_UP' },
    })).status()).toBe(403)
    expect((await request.post(simulatedPurchase, {
      headers: buyerAuth, data: { amount: 25.5, kind: 'TOP_UP' },
    })).status()).toBe(400)
    await navigate(buyer, 'Wallet')
    await buyer.getByText('Get a voucher', { exact: true }).click()
    await buyer.getByLabel('Voucher destination').selectOption({ label: 'Browser Loop Meadow' })
    for (const amount of ['€10', '€25', '€50', '€100']) {
      await expect(buyer.getByRole('radio', { name: amount, exact: true })).toBeVisible()
    }
    await buyer.getByRole('radio', { name: '€25', exact: true }).check()
    await expect(buyer.getByRole('complementary', { name: 'Voucher summary' })).toContainText('€25.00')
    await buyer.getByRole('button', { name: 'Simulate purchase' }).click()
    await expect(buyer.getByRole('status').filter({ hasText: 'voucher created' })).toContainText('€25')
    expect(await (await request.get(api + '/vouchers/merchant-balances', { headers: buyerAuth })).json()).toEqual([])
    await buyer.getByRole('button', { name: 'Use code in redemption form' }).click()
    const code = await buyer.getByLabel('Voucher code', { exact: true }).inputValue()
    await buyer.context().grantPermissions(['clipboard-read', 'clipboard-write'])
    await buyer.getByRole('button', { name: 'Copy code' }).click()
    await expect(buyer.getByText('Code copied.', { exact: true })).toBeVisible()
    expect(await buyer.evaluate<string>('navigator.clipboard.readText()')).toBe(code)
    await buyer.getByRole('button', { name: 'Redeem voucher' }).click()
    await expect(buyer.getByRole('status').filter({ hasText: 'Voucher redeemed' })).toContainText('25.00 EUR added for Browser Loop Meadow')
    expect((await (await request.get(api + '/wallet', { headers: buyerAuth })).json()).balance).toBe('3.00')
    expect((await request.post(api + '/vouchers/redeem', { headers: buyerAuth, data: { code } })).status()).toBe(409)
    const topUpPurchase = await request.post(simulatedPurchase, {
      headers: buyerAuth, data: { amount: 10, kind: 'TOP_UP' },
    })
    expect(topUpPurchase.status()).toBe(201)
    expect(topUpPurchase.headers()['cache-control']).toBe('no-store')
    const topUp = await topUpPurchase.json()
    expect((await (await request.get(api + '/wallet', { headers: buyerAuth })).json()).balance).toBe('3.00')
    expect((await request.post(api + '/vouchers/redeem', {
      headers: buyerAuth, data: { code: topUp.code },
    })).status()).toBe(200)
    expect((await (await request.get(api + '/wallet', { headers: buyerAuth })).json()).balance).toBe('13.00')
    const bankPath = api + '/wallet/bank-account'
    const deposit = { requestId: '539a9270-ea11-48ec-ac3e-83c3410e7e32', kind: 'DEPOSIT', amount: '5.00' }
    expect((await request.post(bankPath + '/transactions', { headers: buyerAuth, data: deposit })).status()).toBe(409)
    await buyer.getByRole('button', { name: 'Add money' }).click()
    await buyer.getByRole('button', { name: 'Generate bank test code' }).click()
    const bankCode = await buyer.getByText('Bank test code', { exact: false }).filter({ has: buyer.locator('code') }).locator('code').innerText()
    await buyer.getByLabel('Bank verification code').fill(bankCode)
    await buyer.getByRole('button', { name: 'Verify personal bank account' }).click()
    await buyer.getByLabel('Bank amount (EUR)').fill('10.00')
    await buyer.getByRole('button', { name: 'Simulate bank transaction' }).click()
    await expect(buyer.getByText('Bank deposit', { exact: true })).toBeVisible()
    await buyer.getByRole('button', { name: 'Withdraw', exact: true }).click()
    await expect(buyer.getByLabel('Bank transaction', { exact: true })).toHaveValue('WITHDRAWAL')
    await buyer.getByLabel('Bank amount (EUR)').fill('3.00')
    await buyer.getByRole('button', { name: 'Simulate bank transaction' }).click()
    await expect(buyer.getByText('Bank withdrawal', { exact: true })).toBeVisible()
    await expect(buyer.getByRole('region', { name: 'Personal wallet' })).toContainText('€20.00')
    const repeatedDeposits = await Promise.all([1, 2].map(() =>
      request.post(bankPath + '/transactions', { headers: buyerAuth, data: deposit })))
    expect(repeatedDeposits.map(response => response.status())).toEqual([200, 200])
    expect(await repeatedDeposits[0].json()).toEqual(await repeatedDeposits[1].json())
    expect((await request.post(bankPath + '/transactions', {
      headers: buyerAuth, data: { requestId: '539a9270-ea11-48ec-ac3e-83c3410e7e33', kind: 'WITHDRAWAL', amount: '26.00' },
    })).status()).toBe(409)
    expect((await (await request.get(api + '/wallet', { headers: buyerAuth })).json()).balance).toBe('25.00')
    const creditsPath = api + '/admin/manual-credits'
    const adjustment = { requestId: '539a9270-ea11-48ec-ac3e-83c3410e7e34', recipientId: buyerId, amount: '2.00', reason: 'Retry check' }
    expect((await request.post(creditsPath, { headers: buyerAuth, data: adjustment })).status()).toBe(403)
    await operator.getByText('Manual credit', { exact: true }).click()
    await operator.getByRole('textbox', { name: 'Customer username or CrowPay ID', exact: true }).fill('BrowserBuyer')
    await operator.getByLabel('Credit amount (EUR)').fill('5.00')
    await operator.getByLabel('Reason for credit').fill('Browser demo adjustment')
    await operator.getByRole('button', { name: 'Review credit' }).click()
    const review = operator.getByRole('region', { name: 'Credit review' })
    await expect(review).toContainText('BrowserBuyer')
    await expect(review).toContainText('Browser demo adjustment')
    expect((await (await request.get(api + '/wallet', { headers: buyerAuth })).json()).balance).toBe('25.00')
    await operator.getByRole('button', { name: 'Confirm credit of €5.00' }).click()
    const creditReceipt = operator.getByRole('region', { name: 'Credit receipt' })
    await expect(creditReceipt).toContainText('€5.00 credited to BrowserBuyer.')
    const creditPosting = await creditReceipt.locator('code').innerText()
    const retries = await Promise.all([1, 2].map(() => request.post(creditsPath, { headers: adminAuth, data: adjustment })))
    expect(retries.map(response => response.status())).toEqual([200, 200])
    expect(await retries[0].json()).toEqual(await retries[1].json())
    expect((await request.post(creditsPath, {
      headers: adminAuth, data: { ...adjustment, reason: 'Different reason' },
    })).status()).toBe(409)
    expect((await (await request.get(api + '/wallet', { headers: buyerAuth })).json()).balance).toBe('32.00')
    const auditResponse = await request.get(api + '/admin/overview/AUDIT', { headers: adminAuth })
    const audit = await auditResponse.json() as { action: string; details: string }[]
    const creditEvents = audit.filter(row => row.action === 'MANUAL_CREDIT').map(row => JSON.parse(row.details))
    expect(creditEvents.filter(event => event.reason === 'Retry check')).toHaveLength(1)
    expect(creditEvents).toContainEqual({ amount: '5.00', currency: 'EUR', reason: 'Browser demo adjustment', postingId: creditPosting })
    const activityPath = api + '/wallet/activity'
    const activity = await request.get(activityPath, { headers: buyerAuth })
    expect(activity.status()).toBe(200)
    const personalActivity = await activity.json()
    expect(personalActivity.entries.map((entry: { kind: string }) => entry.kind)).toEqual(expect.arrayContaining([
      'TRANSFER', 'PAYMENT', 'VOUCHER', 'BANK', 'ADMIN_CREDIT',
    ]))
    const personalCredit = personalActivity.entries.find((entry: { reference: string }) => entry.reference === creditPosting)
    expect(personalCredit).toMatchObject({ amount: '5.00', direction: 'INCOMING', description: null })
    const creditDay = personalCredit.createdAt.slice(0, 10)
    const day = await request.get(activityPath + `?kind=ADMIN_CREDIT&from=${creditDay}&to=${creditDay}`, { headers: buyerAuth })
    expect((await day.json()).entries).toEqual(expect.arrayContaining([personalCredit]))
    expect((await (await request.get(activityPath + '?kind=ADMIN_CREDIT', { headers: sellerAuth })).json()).entries).toEqual([])
    expect((await request.get(activityPath + '?from=2026-02-02&to=2026-02-01', { headers: buyerAuth })).status()).toBe(400)
    await navigate(buyer, 'Activity')
    await buyer.getByLabel('Transaction type').selectOption('ADMIN_CREDIT')
    await buyer.getByRole('button', { name: 'Apply filters' }).click()
    const personalList = buyer.getByRole('list', { name: 'Personal transactions' })
    await expect(personalList.getByRole('listitem')).toHaveCount(2)
    const creditRow = personalList.getByRole('listitem').filter({ hasText: '+€5.00' })
    await creditRow.locator('summary').click()
    await expect(creditRow.getByText(creditPosting, { exact: true })).toBeVisible()
    await buyer.getByLabel('Transaction type').selectOption('PAYMENT')
    await buyer.getByRole('button', { name: 'Apply filters' }).click()
    const paymentRow = personalList.getByRole('listitem').filter({ hasText: '−€5.00' })
    await paymentRow.locator('summary').click()
    await expect(paymentRow.getByText('Paid from personal wallet', { exact: true })).toBeVisible()
    const reconciliation = api + '/admin/ledger-reconciliation'
    expect((await request.get(reconciliation, { headers: buyerAuth })).status()).toBe(403)
    const clean = await request.get(reconciliation, { headers: adminAuth })
    expect(clean.status()).toBe(200)
    expect(await clean.json()).toMatchObject({ discrepancies: 0 })
    if (!/^[0-9a-f-]{36}$/i.test(buyerId)) throw new Error('Invalid test account ID.')
    execFileSync(process.env.CROWPAY_E2E_PSQL!, ['-X', '-v', 'ON_ERROR_STOP=1', '-h', 'localhost',
      '-U', 'postgres', '-d', process.env.CROWPAY_E2E_DB!, '-c',
      `update wallet set balance=balance+5 where user_id=(select id from app_user where payflow_id='${buyerId}')`])
    await operator.getByText('Ledger reconciliation', { exact: true }).click()
    await operator.getByRole('button', { name: 'Run ledger check' }).click()
    await expect(operator.getByText('1 discrepancy needs review.', { exact: true })).toBeVisible()
    const filter = operator.getByRole('button', { name: 'Discrepancies only' })
    await filter.click()
    await expect(filter).toHaveAttribute('aria-pressed', 'true')
    const checkedBalances = operator.getByRole('list', { name: 'Checked balances' })
    await expect(checkedBalances.getByRole('listitem')).toHaveCount(1)
    const inspect = operator.getByRole('button', { name: 'Inspect BrowserBuyer', exact: true })
    const operatorViewport = operator.viewportSize()!
    for (const width of [1440, 768, 320]) {
      await operator.setViewportSize({ width, height: 900 })
      expect(await operator.evaluate('document.documentElement.scrollWidth <= window.innerWidth')).toBe(true)
      await inspect.click()
      await expect(operator.getByRole('heading', { name: 'BrowserBuyer · Personal wallet' })).toBeFocused()
      await expect(operator.locator('.reconciliation-flow').getByText('€5.00', { exact: true })).toBeVisible()
      expect(await operator.evaluate('document.documentElement.scrollWidth <= window.innerWidth')).toBe(true)
      await operator.getByRole('button', { name: 'Back to balances' }).click()
      await expect(inspect).toBeFocused()
    }
    await operator.setViewportSize(operatorViewport)
    await inspect.click()
    const comparison = operator.locator('.reconciliation-flow')
    await expect(comparison).toContainText('€37.00')
    await expect(comparison).toContainText('€32.00')
    await expect(comparison.getByText('€5.00', { exact: true })).toBeVisible()
    await expect(operator.getByRole('list', { name: 'Ledger entries' }).getByRole('listitem').first()).toBeVisible()
    for (const width of [1440, 768]) {
      await operator.setViewportSize({ width, height: 640 })
      const footer = operator.getByRole('contentinfo')
      await footer.scrollIntoViewIfNeeded()
      await expect(footer.getByRole('link', { name: 'Privacy notice' })).toBeInViewport()
      const walletLink = operator.getByRole('navigation', { name: 'Main navigation' }).getByRole('button', { name: 'Wallet' })
      if (width <= 800) await expect(walletLink).toBeInViewport()
      await walletLink.scrollIntoViewIfNeeded()
      await expect(walletLink).toBeInViewport()
    }
    await operator.setViewportSize(operatorViewport)
    expect((await (await request.get(api + '/wallet', { headers: buyerAuth })).json()).balance).toBe('37.00')
    const requestsPath = api + '/merchant-payment-requests'
    const issueRequest = async (description: string, amount: number) => {
      const response = await request.post(requestsPath, {
        headers: sellerAuth, data: { customerId: buyerId, amount, description },
      })
      expect(response.status()).toBe(201)
      return (await response.json()).id as string
    }
    const cancelledId = await issueRequest('Cancelled UI request', 2)
    const cancelPath = requestsPath + '/' + cancelledId + '/cancel'
    expect((await request.post(cancelPath, { headers: buyerAuth })).status()).toBe(403)
    await navigate(seller, 'Payment requests')
    await seller.getByRole('button', { name: 'Refresh sent requests' }).click()
    const sentCancellation = seller.getByRole('listitem').filter({ hasText: 'Cancelled UI request' })
    await expect(sentCancellation.getByText('Pending', { exact: true })).toBeVisible()
    await sentCancellation.getByRole('button', { name: 'Cancel request' }).click()
    await seller.getByRole('button', { name: 'Confirm cancellation' }).click()
    await expect(sentCancellation.getByText('Cancelled', { exact: true })).toBeVisible()
    expect((await request.post(cancelPath, { headers: sellerAuth })).status()).toBe(204)
    await navigate(buyer, 'Payment requests')
    await buyer.getByRole('button', { name: 'Refresh incoming requests' }).click()
    const incomingCancellation = buyer.getByRole('listitem').filter({ hasText: 'Cancelled UI request' })
    await expect(incomingCancellation.getByText('Cancelled', { exact: true })).toBeVisible()
    await expect(incomingCancellation.getByRole('button', { name: 'Review request' })).toHaveCount(0)
    const cancelledConfirmation = await request.post(requestsPath + '/' + cancelledId + '/confirm', { headers: buyerAuth })
    expect(cancelledConfirmation.status()).toBe(409)
    expect(await cancelledConfirmation.json()).toMatchObject({ code: 'REQUEST_CANCELLED' })

    const raceId = await issueRequest('Payment and cancellation race', 30)
    const racePath = requestsPath + '/' + raceId
    const readBalance = async (path: string, headers: typeof buyerAuth) =>
      Number((await (await request.get(api + path, { headers })).json()).balance)
    const merchantBefore = await readBalance('/merchants/me/overview', sellerAuth)
    expect(await readBalance('/wallet', buyerAuth)).toBe(37)
    const [payment, cancellation] = await Promise.all([
      request.post(racePath + '/confirm', { headers: buyerAuth }),
      request.post(racePath + '/cancel', { headers: sellerAuth }),
    ])
    const paid = payment.status() === 200
    expect([payment.status(), cancellation.status()]).toEqual(paid ? [200, 409] : [409, 204])
    const rejected = paid ? cancellation : payment
    expect(await rejected.json()).toMatchObject({ code: paid ? 'REQUEST_COMPLETED' : 'REQUEST_CANCELLED' })
    const terminalState = {
      id: raceId, status: paid ? 'COMPLETED' : 'CANCELLED',
      cancelledAt: paid ? null : expect.any(String),
    }
    for (const [path, headers] of [['/me', buyerAuth], ['/sent', sellerAuth]] as const) {
      const history = await request.get(requestsPath + path, { headers })
      const state = path === '/me' ? { ...terminalState, paid }
        : { ...terminalState, paidAt: paid ? expect.any(String) : null }
      expect(await history.json()).toContainEqual(expect.objectContaining(state))
    }
    const walletCharge = paid ? Number((await payment.json()).walletAmount) : 0
    expect(await readBalance('/wallet', buyerAuth)).toBe(37 - walletCharge)
    expect(await readBalance('/merchants/me/overview', sellerAuth)).toBe(merchantBefore + (paid ? 30 : 0))
    const raceActivity = await request.get(activityPath + '?kind=PAYMENT', { headers: buyerAuth })
    const { entries } = await raceActivity.json()
    expect(entries.filter((entry: { description: string }) => entry.description === 'Payment and cancellation race'))
      .toHaveLength(paid ? 1 : 0)
    expect(entries.filter((entry: { description: string }) => entry.description === 'Cancelled UI request')).toHaveLength(0)
    await operator.getByLabel('Records').selectOption('USERS')
    const customer = operator.getByRole('listitem').filter({ hasText: 'BrowserBuyer' })
    await customer.getByRole('button', { name: 'Block', exact: true }).click()
    await expect(customer.getByRole('button', { name: 'Unblock', exact: true })).toBeVisible()
    await buyer.reload()
    await expect(buyer.getByRole('heading', { name: 'Sign in' })).toBeVisible()
  } finally {
    await Promise.all([operator.close(), seller.close(), buyer.close()])
  }
})

import type { components, operations } from './api.generated'
import type { TransactionQuery } from '../TransactionHistory'

type Api = components['schemas']
let currentAccessToken: string | null = null
type AccountProfile = Api['Account']
type Wallet = Api['Wallet']
type WalletResult = Wallet | 'unavailable' | null
type MerchantBalance = Api['MerchantBalance']
type MerchantBalances = MerchantBalance[] | 'unavailable'
type TransferHistory = Api['TransferHistory'][]
export type Profile = AccountProfile & {
  wallet: WalletResult
  merchantBalances: MerchantBalances
  history: TransferHistory | 'unavailable'
  shops: Api['Shop'][] | 'unavailable'
  paymentRequests: PaymentRequest[] | 'unavailable'
  merchant: Api['Merchant'] | 'unavailable' | null
  canRequestPayment: boolean
  sentRequests: SentRequests
  merchantHistory: MerchantHistory
}

type MerchantHistory = Api['MerchantHistory'][] | 'unavailable'

async function loadMerchantHistory(options: RequestInit): Promise<MerchantHistory> {
  try {
    const response = await fetch('/api/v1/payments/merchant/history', options)
    if (response.ok) return await response.json() as MerchantHistory
  } catch {
    return 'unavailable'
  }
  return 'unavailable'
}

type SentRequests = Api['SentRequest'][] | 'unavailable'
type MerchantOverview = operations['getMerchantOverview']['responses'][200]['content']['application/json']
export type MerchantDashboard = {
  merchant: Api['Merchant'] | null
  overview: MerchantOverview | null
  canRequestPayment: boolean
  sentRequests: SentRequests
}

export type PaymentRequest = Api['PaymentRequest']

const requestPath = '/api/v1/merchant-payment-requests'

async function loadSentRequests(options: RequestInit): Promise<SentRequests> {
  try {
    const response = await fetch(requestPath + '/sent', options)
    if (response.ok) return await response.json() as SentRequests
  } catch {
    return 'unavailable'
  }
  return 'unavailable'
}

export async function refreshSentRequests() {
  return navigator.locks.request('payflow-session', async () => {
    const headers = await refreshAuthorization()
    return loadSentRequests({ headers, cache: 'no-store' })
  })
}

async function loadPaymentRequests(options: RequestInit): Promise<Profile['paymentRequests']> {
  try {
    const response = await fetch(requestPath + '/me', options)
    if (response.ok) return await response.json() as PaymentRequest[]
  } catch {
    return 'unavailable'
  }
  return 'unavailable'
}

async function loadMerchantMembership(options: RequestInit): Promise<Profile['merchant']> {
  try {
    const response = await fetch('/api/v1/merchants/me', options)
    if (response.status === 404) return null
    if (response.ok) return await response.json() as Api['Merchant']
  } catch {
    return 'unavailable'
  }
  return 'unavailable'
}

async function loadShops(options: RequestInit): Promise<Profile['shops']> {
  try {
    const response = await fetch('/api/v1/payments/merchant/shops', options)
    if (response.ok) return await response.json() as Profile['shops']
  } catch {
    return 'unavailable'
  }
  return 'unavailable'
}

async function loadTransferHistory(options: RequestInit): Promise<Profile['history']> {
  try {
    const response = await fetch('/api/v1/payments/p2p', options)
    if (response.ok) return await response.json() as TransferHistory
  } catch {
    return 'unavailable'
  }
  return 'unavailable'
}

async function loadMerchantBalances(options: RequestInit): Promise<MerchantBalances> {
  try {
    const response = await fetch('/api/v1/vouchers/merchant-balances', options)
    if (response.ok) return await response.json() as MerchantBalance[]
  } catch {
    return 'unavailable'
  }
  return 'unavailable'
}

async function loadBalances(options: RequestInit) {
  const [wallet, merchantBalances] = await Promise.all([loadWallet(options), loadMerchantBalances(options)])
  return { wallet, merchantBalances }
}

async function loadWallet(options: RequestInit): Promise<WalletResult> {
  try {
    const response = await fetch('/api/v1/wallet', options)
    if (response.status === 404) return null
    if (!response.ok) return 'unavailable'
    return await response.json() as Wallet
  } catch {
    return 'unavailable'
  }
}

async function postAuth(action: string, body?: object, authorization?: { Authorization: string }) {
  const csrf = await fetch('/api/v1/auth/csrf', { cache: 'no-store' })
  if (!csrf.ok) throw new Error('The sign-in service is unavailable.')
  const { headerName, token } = await csrf.json()
  return fetch('/api/v1/auth/' + action, {
    method: 'POST',
    credentials: 'same-origin',
    headers: { ...authorization, [headerName]: token, 'Content-Type': 'application/json' },
    body: body && JSON.stringify(body),
  })
}

export async function registerAccount(input: Api['Register']) {
  const response = await fetch('/api/v1/auth/register', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(input),
  })
  if (response.status === 409) throw new Error('That username or email address is already in use.')
  if (!response.ok) throw new Error('Account creation failed. Check your details and try again.')
}

export async function accountSecurity(action: 'password' | 'email-verification/request' | 'email-verification/confirm'
  | 'password-reset/request' | 'password-reset/confirm', input?: object) {
  return navigator.locks.request('payflow-session', async () => {
    const recovery = action.startsWith('password-reset/')
    const headers = recovery ? undefined : await refreshAuthorization()
    const response = await postAuth(action, input, headers)
    if (response.status === 404) throw new Error('This feature requires the local mail profile.')
    if (response.status === 401 && action === 'password') throw new Error('Check your current password.')
    if (response.status === 409) throw new Error('Email verification is unavailable for this account.')
    if (!response.ok) throw new Error('Check the code or password details and try again.')
    if (action === 'email-verification/request') return await response.json() as { recipient: string; code: string }
    return null
  })
}

// Rotation consumes a cookie once, so tabs must exchange it one at a time.
export function loadSession(username?: string, password?: string): Promise<Profile | null> {
  return navigator.locks.request('payflow-session', async () => {
    const signingIn = username !== undefined
    const response = signingIn
      ? await postAuth('login', { username, password })
      : await postAuth('refresh')
    if (response.status === 401 && !signingIn) {
      currentAccessToken = null
      return null
    }
    if (response.status === 401) throw new Error('Check your username and password.')
    if (response.status === 429) {
      const minutes = Math.ceil(Number(response.headers.get('Retry-After') || 900) / 60)
      throw new Error(`Too many attempts. Try again in ${minutes} min.`)
    }
    if (!response.ok) throw new Error('Could not sign in. Please try again.')
    const { accessToken }: Api['Token'] = await response.json()
    currentAccessToken = accessToken
    const options: RequestInit = {
      headers: { Authorization: 'Bearer ' + accessToken }, cache: 'no-store',
    }
    const profile = await fetch('/api/v1/users/me', options)
    if (!profile.ok) throw new Error('Your account could not be loaded.')
    const account: AccountProfile = await profile.json()
    const [balances, history, shops, paymentRequests, merchantRequests, merchantHistory] = await Promise.all([
      loadBalances(options), loadTransferHistory(options), loadShops(options),
      loadPaymentRequests(options), loadMerchantMembership(options).then(async merchant => {
        const allowed = merchant !== null && merchant !== 'unavailable' && merchant.status === 'APPROVED'
          && (merchant.role === 'OWNER' || merchant.role === 'MANAGER')
        return { merchant, canRequestPayment: allowed, sentRequests: allowed ? await loadSentRequests(options) : [] }
      }), loadMerchantHistory(options),
    ])
    return { ...account, ...balances, history, shops, paymentRequests, merchantHistory, ...merchantRequests }
  })
}

export async function signOut() {
  await navigator.locks.request('payflow-session', async () => {
    if (!(await postAuth('logout')).ok) throw new Error('Could not sign out. Please try again.')
    currentAccessToken = null
  })
}

export async function redeemVoucher(code: string) {
  return navigator.locks.request('payflow-session', async () => {
    const headers = await refreshAuthorization()
    const response = await fetch('/api/v1/vouchers/redeem', {
      method: 'POST',
      headers: { ...headers, 'Content-Type': 'application/json' },
      body: JSON.stringify({ code }),
    })
    if (response.status === 409) throw new Error('This voucher is unavailable.')
    if (!response.ok) throw new Error('Could not redeem the voucher.')
    const result: { amount: string; currency: string; merchantName: string | null } = await response.json()
    return { ...result, ...await loadBalances({ headers, cache: 'no-store' }) }
  })
}

type SimulatedPurchase = operations['simulateVoucherPurchase']['requestBody']['content']['application/json']
export async function simulateVoucherPurchase(input: SimulatedPurchase): Promise<Api['Voucher']> {
  return navigator.locks.request('payflow-session', async () => {
    const headers = await refreshAuthorization()
    const response = await fetch('/api/v1/vouchers/simulated-purchases', {
      method: 'POST',
      headers: { ...headers, 'Content-Type': 'application/json' },
      cache: 'no-store',
      body: JSON.stringify(input),
    })
    if (response.status === 409) throw new Error('This merchant is no longer available.')
    if (!response.ok) throw new Error('Could not simulate the voucher purchase.')
    return response.json()
  })
}

async function refreshAuthorization() {
  const session = await postAuth('refresh')
  if (session.status === 401) {
    currentAccessToken = null
    throw new Error('Your session expired. Reload the page to sign in again.')
  }
  if (!session.ok) throw new Error('Could not renew your session.')
  const { accessToken }: Api['Token'] = await session.json()
  currentAccessToken = accessToken
  return { Authorization: 'Bearer ' + accessToken }
}

export async function findRecipient(query: string) {
  return navigator.locks.request('payflow-session', async () => {
    const headers = await refreshAuthorization()
    const response = await fetch('/api/v1/payments/p2p/recipient?' + new URLSearchParams({ query }), {
      headers, cache: 'no-store',
    })
    if (response.status === 404) throw new Error('No eligible recipient matches that username or CrowPay ID.')
    if (!response.ok) throw new Error('The recipient could not be verified.')
    return await response.json() as Api['Recipient']
  })
}

export function loadMerchantDashboard(): Promise<MerchantDashboard> {
  return navigator.locks.request('payflow-session', async () => {
    let headers = currentAccessToken ? { Authorization: 'Bearer ' + currentAccessToken } : await refreshAuthorization()
    let response = await fetch('/api/v1/merchants/me', { headers, cache: 'no-store' })
    if (response.status === 401) {
      headers = await refreshAuthorization()
      response = await fetch('/api/v1/merchants/me', { headers, cache: 'no-store' })
    }
    const options = { headers, cache: 'no-store' } as const
    if (response.status === 404) {
      return { merchant: null, overview: null, canRequestPayment: false, sentRequests: [] }
    }
    if (!response.ok) throw new Error('Your merchant information could not be loaded.')
    const merchant: Api['Merchant'] = await response.json()
    if (merchant.status !== 'APPROVED' || merchant.role === 'EMPLOYEE') {
      return { merchant, overview: null, canRequestPayment: false, sentRequests: [] }
    }
    const summary = await fetch('/api/v1/merchants/me/overview', options)
    if (summary.status === 403) {
      return { merchant, overview: null, canRequestPayment: false, sentRequests: [] }
    }
    if (!summary.ok) throw new Error('Your company wallet could not be loaded.')
    const overview: MerchantOverview = await summary.json()
    return { merchant, overview, canRequestPayment: true, sentRequests: await loadSentRequests(options) }
  })
}

export async function registerMerchant(name: string): Promise<Api['Merchant']> {
  return navigator.locks.request('payflow-session', async () => {
    const headers = await refreshAuthorization()
    const response = await fetch('/api/v1/merchants', {
      method: 'POST', headers: { ...headers, 'Content-Type': 'application/json' },
      body: JSON.stringify({ name }),
    })
    if (response.status === 409) throw new Error('A merchant membership already exists. Refresh the status to see it.')
    if (!response.ok) throw new Error('The merchant application could not be submitted.')
    return response.json()
  })
}

async function merchantAccountRequest<T>(path: string, method: 'GET' | 'POST', conflict: string,
  body?: object, accessDenied = 'Only the owner of an approved merchant can manage payouts.'): Promise<T> {
  return navigator.locks.request('payflow-session', async () => {
    function send(headers: { Authorization: string }) {
      return fetch('/api/v1/merchants/me/' + path, {
        method, cache: 'no-store', headers: body ? { ...headers, 'Content-Type': 'application/json' } : headers,
        body: body && JSON.stringify(body),
      })
    }
    let response = await send(currentAccessToken ? { Authorization: 'Bearer ' + currentAccessToken } : await refreshAuthorization())
    if (response.status === 401) response = await send(await refreshAuthorization())
    if (response.status === 403) throw new Error(accessDenied)
    if (response.status === 409) throw new Error(conflict)
    if (!response.ok) throw new Error('The merchant request could not be completed.')
    return response.json()
  })
}

export function loadMerchantPayoutAccount() {
  return merchantAccountRequest<Api['MerchantPayoutAccount']>('payout-account', 'GET', 'The demo account is unavailable.')
}

export function startMerchantPayoutVerification(accountHolder: string, iban: string) {
  return merchantAccountRequest<{ code: string }>('payout-account/verification', 'POST',
    'This demo bank account is already verified. Reopen the Merchant area to refresh its status.', { accountHolder, iban })
}

export function confirmMerchantPayoutAccount(code: string) {
  return merchantAccountRequest<Api['MerchantPayoutAccount']>('payout-account/confirmation', 'POST',
    'The verification code is invalid or expired.', { code })
}

export function createMerchantPayout(requestId: string, amount: string) {
  return merchantAccountRequest<Api['MerchantPayoutReceipt']>('payouts', 'POST',
    'The payout could not be booked. Check your company balance and demo account status.', { requestId, amount })
}

function transactionSearch(filters: TransactionQuery) {
  const query = new URLSearchParams({ page: String(filters.page) })
  if (filters.kind) query.set('kind', filters.kind)
  if (filters.from) query.set('from', filters.from)
  if (filters.to) query.set('to', filters.to)
  return query.toString()
}

export function loadMerchantTransactions(filters: TransactionQuery) {
  return merchantAccountRequest<Api['MerchantTransactionPage']>('transactions?' + transactionSearch(filters), 'GET',
    'Merchant history is temporarily unavailable.', undefined,
    'Only owners and managers of approved merchants can view the company history.')
}

export function loadCustomerActivity(filters: TransactionQuery): Promise<Api['CustomerActivityPage']> {
  return navigator.locks.request('payflow-session', async () => {
    let headers = currentAccessToken ? { Authorization: 'Bearer ' + currentAccessToken } : await refreshAuthorization()
    const url = '/api/v1/wallet/activity?' + transactionSearch(filters)
    let response = await fetch(url, { headers, cache: 'no-store' })
    if (response.status === 401) {
      headers = await refreshAuthorization()
      response = await fetch(url, { headers, cache: 'no-store' })
    }
    if (response.status === 400) throw new Error('Check the activity filters and try again.')
    if (!response.ok) throw new Error('Your activity could not be loaded.')
    return response.json()
  })
}
const customerBankPath = '/api/v1/wallet/bank-account'
type CustomerBankMovement = operations['createCustomerBankTransaction']['requestBody']['content']['application/json']
async function customerBankRequest<R>(path: string, method: 'GET' | 'POST',
  read: (response: Response, headers: { Authorization: string }) => Promise<R>, conflict: string, body?: object): Promise<R> {
  return navigator.locks.request('payflow-session', async () => {
    let headers = currentAccessToken ? { Authorization: 'Bearer ' + currentAccessToken } : await refreshAuthorization()
    const send = () => fetch(customerBankPath + path, {
      method, cache: 'no-store', headers: body ? { ...headers, 'Content-Type': 'application/json' } : headers,
      body: body && JSON.stringify(body),
    })
    let response = await send()
    if (response.status === 401) {
      headers = await refreshAuthorization()
      response = await send()
    }
    if (response.status === 409) throw new Error(conflict)
    if (!response.ok) throw new Error('The simulated bank account request could not be completed.')
    return read(response, headers)
  })
}

export function loadCustomerBank() {
  return customerBankRequest('', 'GET', async response => await response.json() as Api['CustomerBankAccount'], '')
}

export function startCustomerBankVerification() {
  return customerBankRequest('/verification', 'POST', async response => await response.json() as { code: string },
    'This account is already verified. Refresh the account status.')
}

export function verifyCustomerBank(code: string) {
  return customerBankRequest('/confirmation', 'POST', async () => undefined,
    'The verification code is invalid, expired, or already used.', { code })
}

export function moveCustomerBankFunds(input: CustomerBankMovement) {
  return customerBankRequest('/transactions', 'POST', async (response, headers) => ({
    receipt: await response.json() as Api['CustomerBankTransaction'],
    wallet: await loadWallet({ headers, cache: 'no-store' }),
  }), 'The transaction could not be booked. Check your verified account and available wallet funds.', input)
}

export async function adminRequest(path: string, method = 'GET', body?: object): Promise<unknown> {
  return navigator.locks.request('payflow-session', async () => {
    const headers = await refreshAuthorization()
    const response = await fetch('/api/v1/admin/' + path, {
      method, headers: body ? { ...headers, 'Content-Type': 'application/json' } : headers,
      cache: 'no-store', body: body && JSON.stringify(body),
    })
    if (response.status === 403) throw new Error('Administrator access is required.')
    if (!response.ok) throw new Error(`The administration request failed (HTTP ${response.status}).`)
    if (response.status === 204) return undefined
    return response.json()
  })
}
export async function createPaymentRequest(customerId: string, amount: string, description: string) {
  return navigator.locks.request('payflow-session', async () => {
    const headers = await refreshAuthorization()
    const response = await fetch(requestPath, {
      method: 'POST',
      headers: { ...headers, 'Content-Type': 'application/json' },
      body: JSON.stringify({ customerId, amount, description }),
    })
    if (response.status === 404) throw new Error('The customer is unavailable.')
    if (!response.ok) throw new Error('The payment request could not be created.')
    return loadSentRequests({ headers, cache: 'no-store' })
  })
}

export async function confirmPaymentRequest(id: string) {
  return navigator.locks.request('payflow-session', async () => {
    const headers = await refreshAuthorization()
    const response = await fetch(`${requestPath}/${id}/confirm`, { method: 'POST', headers })
    if (response.status === 409) {
      const error = await response.json().catch(() => null)
      if (error?.code === 'INSUFFICIENT_FUNDS') throw new Error(error.message)
      if (error?.code === 'REQUEST_CANCELLED') throw new PaymentRequestConflict(error.message)
    }
    if (!response.ok) throw new Error('The payment could not be confirmed. You can retry the same request.')
    const receipt: Api['MerchantReceipt'] = await response.json()
    const options: RequestInit = { headers, cache: 'no-store' }
    const [balances, paymentRequests, merchantHistory] = await Promise.all([
      loadBalances(options), loadPaymentRequests(options), loadMerchantHistory(options),
    ])
    return { ...balances, paymentRequests, merchantHistory, receipt }
  })
}

export class PaymentRequestConflict extends Error {}

export async function refreshPaymentRequests() {
  return navigator.locks.request('payflow-session', async () => {
    const headers = await refreshAuthorization()
    return loadPaymentRequests({ headers, cache: 'no-store' })
  })
}

export async function cancelPaymentRequest(id: string) {
  return navigator.locks.request('payflow-session', async () => {
    const headers = await refreshAuthorization()
    const response = await fetch(`${requestPath}/${id}/cancel`, { method: 'POST', headers })
    if (response.status === 409) throw new PaymentRequestConflict('A completed payment request cannot be cancelled.')
    if (!response.ok) throw new Error('The request could not be cancelled. Try again.')
    return loadSentRequests({ headers, cache: 'no-store' })
  })
}

export async function payMerchant(requestId: string, merchantId: string, amount: string) {
  return navigator.locks.request('payflow-session', async () => {
    const headers = await refreshAuthorization()
    const response = await fetch('/api/v1/payments/merchant', {
      method: 'POST',
      headers: { ...headers, 'Content-Type': 'application/json', 'Idempotency-Key': requestId },
      body: JSON.stringify({ merchantId, amount }),
    }).catch(() => { throw new Error('The payment outcome is unknown. Confirm again to retry the same payment.') })
    if (response.status === 404) throw new Error('This merchant is unavailable.')
    if (response.status === 422) throw new Error('A merchant payment limit was exceeded.')
    if (response.status === 409) {
      const error = await response.json().catch(() => null)
      if (error?.code === 'INSUFFICIENT_FUNDS') throw new Error(error.message)
    }
    if (!response.ok) throw new Error('The merchant payment could not be confirmed.')
    const receipt: Api['MerchantReceipt'] = await response.json()
    const options: RequestInit = { headers, cache: 'no-store' }
    const [balances, merchantHistory] = await Promise.all([loadBalances(options), loadMerchantHistory(options)])
    return { ...receipt, ...balances, merchantHistory }
  })
}

export async function sendTransfer(requestId: string, recipientId: string, amount: string) {
  return navigator.locks.request('payflow-session', async () => {
    const headers = await refreshAuthorization()
    let response: Response
    try {
      response = await fetch('/api/v1/payments/p2p', {
        method: 'POST',
        headers: { ...headers, 'Content-Type': 'application/json', 'Idempotency-Key': requestId },
        body: JSON.stringify({ recipientId, amount }),
      })
    } catch {
      throw new Error('The transfer outcome is unknown. Confirm again to retry the same transfer.')
    }
    if (response.status === 404) throw new Error('The recipient could not be found or cannot receive transfers.')
    if (response.status === 422) throw new Error('A transfer limit was exceeded.')
    if (response.status === 409) {
      const error = await response.json().catch(() => null)
      if (error?.code === 'INSUFFICIENT_FUNDS') throw new Error('Your personal wallet has insufficient funds.')
      throw new Error('The transfer could not be completed because of a conflict.')
    }
    if (!response.ok) throw new Error('The transfer could not be confirmed. Retry the same transfer.')
    const receipt: Api['Transfer'] = await response.json()
    const options: RequestInit = { headers, cache: 'no-store' }
    const [wallet, history] = await Promise.all([loadWallet(options), loadTransferHistory(options)])
    return { ...receipt, wallet, history }
  })
}

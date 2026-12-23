import { lazy, Suspense, useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { faCrow } from '@fortawesome/free-solid-svg-icons'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { ArrowDownLeft, ArrowUpRight, Bell, CircleCheck, Eye, EyeOff, Landmark, List, LogOut, Plus, ReceiptText, Send, Shield, ShoppingBag, Store, User, Wallet } from 'lucide-react'
import { useLocation, useNavigate } from 'react-router-dom'
import { findRecipient, loadSession, redeemVoucher, sendTransfer, signOut, type Profile } from './services/session'
import './App.css'
import MerchantCheckout from './MerchantCheckout'
import VoucherPurchase from './VoucherPurchase'
import MerchantPaymentRequests from './MerchantPaymentRequests'
import Administration from './Administration'
import { AccountAccess, AccountSecurity, type AccessView } from './AccountAccess'
import { euros, type PaymentReceipt } from './paymentDisplay'
import { AccountPrivacy } from './Privacy'
import AppFooter from './AppFooter'
import CustomerBank from './CustomerBank'
import CustomerActivity from './CustomerActivity'

const transferDate = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'short' })
const merchantRoles = { OWNER: 'Merchant owner', MANAGER: 'Merchant manager', EMPLOYEE: 'Merchant employee' }
const MerchantArea = lazy(() => import('./MerchantArea'))
const navigation = [
  ['wallet', 'Wallet', Wallet], ['send', 'Send money', Send],
  ['activity', 'Activity', List], ['requests', 'Payment requests', ReceiptText],
  ['checkout', 'Checkout', ShoppingBag], ['account', 'Account', User], ['merchant', 'Merchant', Store],
] as const
type Page = typeof navigation[number][0] | 'admin' | 'receipt'

function App() {
  const [profile, setProfile] = useState<Profile | null>(null)
  const [busy, setBusy] = useState(true)
  const [error, setError] = useState('')
  const [visible, setVisible] = useState(false)
  const [masked, setMasked] = useState(false)
  const [bankKind, setBankKind] = useState<'DEPOSIT' | 'WITHDRAWAL'>('DEPOSIT')
  const bankDetails = useRef<HTMLDetailsElement>(null)
  const [accessView, setAccessView] = useState<AccessView>('login')
  const [accessNotice, setAccessNotice] = useState('')
  const [voucherMessage, setVoucherMessage] = useState('')
  const [voucherError, setVoucherError] = useState('')
  const [transfer, setTransfer] = useState<{ id: string; recipientId: string; username: string; amount: string } | null>(null)
  const [transferError, setTransferError] = useState('')
  const [transferField, setTransferField] = useState<'recipient' | 'amount' | null>(null)
  const [receipt, setReceipt] = useState<PaymentReceipt | null>(null)
  const { pathname } = useLocation()
  const navigateTo = useNavigate()
  const signedIn = profile !== null
  const route = pathname.replace(/^\/|\/$/g, '')
  const page: Page = route === 'receipt' && receipt ? 'receipt'
    : route === 'admin' && profile?.role === 'ADMIN' ? 'admin'
    : navigation.find(([id]) => id === route)?.[0] ?? 'wallet'
  const appContent = useRef<HTMLElement>(null)
  const transferForm = useRef<HTMLFormElement>(null)
  const redemptionDetails = useRef<HTMLDetailsElement>(null)
  const redemptionInput = useRef<HTMLInputElement>(null)
  const purchaseDetails = useRef<HTMLDetailsElement>(null)

  function navigate(next: Page) {
    const path = next === 'wallet' ? '/' : '/' + next
    if (path !== pathname) navigateTo(path)
  }

  useEffect(() => {
    if (signedIn) {
      appContent.current?.focus({ preventScroll: true })
      window.scrollTo(0, 0)
    }
  }, [pathname, signedIn])

  const updateMerchantRequests = useCallback(({ merchant, canRequestPayment, sentRequests }: Pick<Profile, 'merchant' | 'canRequestPayment' | 'sentRequests'>) => {
    setProfile(current => current && { ...current, merchant, canRequestPayment, sentRequests })
  }, [])

  function showReceipt(next: PaymentReceipt) {
    setReceipt(next)
    navigate('receipt')
  }

  useEffect(() => {
    let active = true
    loadSession()
      .then(result => { if (active) setProfile(result) })
      .catch(() => { if (active) setError('Cannot reach your account. Please try signing in again.') })
      .finally(() => { if (active) setBusy(false) })
    return () => { active = false }
  }, [])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const data = new FormData(form)
    setError('')
    setBusy(true)
    try {
      const result = await loadSession(String(data.get('username')).trim(), String(data.get('password')))
      form.reset()
      setVisible(false)
      setProfile(result)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Sign-in failed.')
    } finally { setBusy(false) }
  }

  async function logout() {
    setBusy(true)
    setError('')
    try {
      await signOut()
      clearSession()
    }
    catch { setError('Could not sign out. Please try again.') }
    finally { setBusy(false) }
  }

  function clearSession(notice = '') {
    setMasked(false)
    setBankKind('DEPOSIT')
    setProfile(null)
    setVoucherMessage('')
    setVoucherError('')
    setTransfer(null)
    setTransferError('')
    setTransferField(null)
    setReceipt(null)
    navigateTo('/', { replace: true })
    openAccess('login', notice)
  }

  function openAccess(view: AccessView, notice = '') {
    setAccessView(view)
    setError('')
    setAccessNotice(notice)
  }

  async function reviewTransfer(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const query = String(data.get('recipient')).trim()
    const amount = String(data.get('amount')).trim().replace(',', '.')
    setTransferError('')
    setTransferField(null)
    if (!query) {
      setTransferError('Enter a username or CrowPay ID.')
      setTransferField('recipient')
      transferForm.current?.querySelector<HTMLInputElement>('[name=recipient]')?.focus()
      return
    }
    if (!/^\d{1,17}(?:\.\d{1,2})?$/.test(amount) || !/[1-9]/.test(amount)) {
      setTransferError('Enter a positive amount with up to two decimal places.')
      setTransferField('amount')
      transferForm.current?.querySelector<HTMLInputElement>('[name=amount]')?.focus()
      return
    }
    setBusy(true)
    try {
      const recipient = await findRecipient(query)
      setTransfer({ id: crypto.randomUUID(), recipientId: recipient.id, username: recipient.username, amount })
    } catch (failure) {
      setTransferError(failure instanceof Error ? failure.message : 'The recipient could not be verified.')
      setTransferField('recipient')
      transferForm.current?.querySelector<HTMLInputElement>('[name=recipient]')?.focus()
    } finally { setBusy(false) }
  }

  async function confirmTransfer() {
    if (!transfer || busy) return
    setBusy(true)
    setTransferError('')
    try {
      const result = await sendTransfer(transfer.id, transfer.recipientId, transfer.amount)
      setProfile(current => current && { ...current, wallet: result.wallet, history: result.history })
      showReceipt({ title: `${euros(result.amount)} sent`, counterparty: transfer.username,
        source: 'Personal wallet', reference: result.postingId })
      setTransfer(null)
      transferForm.current?.reset()
    } catch (failure) {
      setTransferError(failure instanceof Error ? failure.message : 'Could not confirm the transfer.')
    } finally { setBusy(false) }
  }

  async function redeem(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const code = String(new FormData(form).get('code')).trim()
    setVoucherMessage('')
    setVoucherError('')
    if (!/^[A-Za-z0-9_-]{32}$/.test(code)) {
      setVoucherError('Enter a valid CrowPay voucher code.')
      return
    }
    setBusy(true)
    try {
      const { amount, currency, merchantName, wallet, merchantBalances } = await redeemVoucher(code)
      setProfile(current => current && { ...current, wallet, merchantBalances })
      setVoucherMessage(merchantName
        ? `Voucher redeemed. ${amount} ${currency} added for ${merchantName}.`
        : `Voucher redeemed. ${amount} ${currency} added to your wallet.`)
      form.reset()
    } catch (failure) {
      setVoucherError(failure instanceof Error ? failure.message : 'Could not redeem the voucher.')
    } finally { setBusy(false) }
  }

  function usePurchasedVoucher(code: string) {
    if (!redemptionDetails.current || !redemptionInput.current) return
    redemptionDetails.current.open = true
    redemptionInput.current.value = code
    setVoucherError('')
    setVoucherMessage('')
    redemptionInput.current.focus()
  }

  function openBank(kind: typeof bankKind) {
    setBankKind(kind)
    const details = bankDetails.current
    if (!details) return
    details.open = true
    details.querySelector('summary')?.focus()
    details.scrollIntoView({ block: 'center' })
  }

  function sendAgain(username: string) {
    const form = transferForm.current
    if (!form) return
    setTransfer(null)
    setTransferError('')
    setTransferField(null)
    form.reset()
    const field = form.elements.namedItem('recipient')
    if (field instanceof HTMLInputElement) field.value = username
    navigate('send')
  }

  async function refreshWallet() {
    setBusy(true)
    setError('')
    try {
      const current = await loadSession()
      if (current) setProfile(current)
      else clearSession('Your session expired. Sign in to refresh your balances.')
    } catch {
      setError('Could not refresh your wallet. Try again.')
    } finally { setBusy(false) }
  }

  const pendingRequests = profile?.paymentRequests === 'unavailable' ? null
    : profile?.paymentRequests.filter(item => item.status === 'PENDING') ?? []
  const recipients = Array.isArray(profile?.history)
    ? [...new Set(profile.history.filter(item => item.direction === 'OUTGOING').map(item => item.counterpartyName))].slice(0, 4)
    : []

  const recent = profile ? [
    ...(Array.isArray(profile.history) ? profile.history.map(item => ({
      id: item.postingId, name: item.counterpartyName, date: item.createdAt,
      detail: item.direction === 'INCOMING' ? 'Received transfer' : 'Sent transfer',
      amount: `${item.direction === 'INCOMING' ? '+' : '−'}${euros(item.amount)}`,
    })) : []),
    ...(Array.isArray(profile.merchantHistory) ? profile.merchantHistory.map(item => ({
      id: item.id + item.direction, name: item.counterparty, date: item.createdAt,
      detail: item.direction === 'SALE' ? 'Merchant sale' : 'Purchase',
      amount: `${item.direction === 'SALE' ? '+' : '−'}${euros(item.amount)}`,
    })) : []),
  ].sort((a, b) => Date.parse(b.date) - Date.parse(a.date)).slice(0, 3) : []

  return <div className={profile ? 'shell app-shell' : 'shell'}>
    <header className={profile ? 'payment-header' : 'shell-rail'}>
    <div className={profile ? 'header-inner' : 'brand'}>
      <div className="wordmark">
        <span className="wordmark-icon" aria-hidden="true">
          <FontAwesomeIcon icon={faCrow} />
        </span>
        CrowPay
      </div>
      {profile ? <>
        <div className="account-tools">
        <button type="button" className="notification" disabled={busy} onClick={() => navigate('requests')}
          aria-label={pendingRequests ? `Payment notifications, ${pendingRequests.length} open` : 'Payment notifications'}>
          <Bell aria-hidden="true" />
          {!!pendingRequests?.length && <span>{pendingRequests.length}</span>}
        </button>
        <button type="button" className="profile-link" disabled={busy} onClick={() => navigate('account')}>
        <span className="avatar">{profile.username.slice(0, 2).toUpperCase()}</span>
        <span className="signed-in-account">
          <strong>{profile.username}</strong>
          {profile.role === 'ADMIN' && <span>Administrator</span>}
          {profile.role === 'USER' && (!profile.merchant || profile.merchant === 'unavailable') &&
            <span>{profile.merchant === null ? 'Customer' : 'User'}</span>}
          {profile.merchant && profile.merchant !== 'unavailable' && <>
            <span>{merchantRoles[profile.merchant.role]} · {profile.merchant.name}</span>
            {profile.merchant.status !== 'APPROVED' &&
              <span>{profile.merchant.status === 'PENDING' ? 'Application pending' : 'Application rejected'}</span>}
          </>}
        </span>
        </button>
        <button type="button" className="nav-signout" aria-label="Sign out" title="Sign out" disabled={busy} onClick={logout}>
          <LogOut className="app-icon" aria-hidden="true" />
        </button>
        </div>
        <nav className="app-nav" aria-label="Main navigation">
          <div className="primary-nav">
          {navigation.slice(0, 4).map(([id, label, Icon]) => <button key={id} type="button" disabled={busy} aria-label={label}
            aria-current={page === id ? 'page' : undefined} onClick={() => navigate(id)}>
            <Icon className="app-icon" aria-hidden="true" />{id === 'requests' ? 'Requests' : id === 'send' ? 'Send' : label}
          </button>)}
          </div>
          <div className="secondary-nav">
          {navigation.slice(4).map(([id, label, Icon]) => <button key={id} type="button" disabled={busy}
            aria-current={page === id ? 'page' : undefined} onClick={() => navigate(id)}>
            <Icon className="app-icon" aria-hidden="true" />{label}
          </button>)}
          {profile.role === 'ADMIN' && <button type="button" disabled={busy}
            aria-current={page === 'admin' ? 'page' : undefined} onClick={() => navigate('admin')}>
            <Shield className="app-icon" aria-hidden="true" focusable="false" />Administration
          </button>}
          </div>
        </nav>
      </> : <div className="brand-copy"><h2>Your CrowPay account</h2></div>}
    </div>
    </header>
    <div className="shell-body">
    <main ref={appContent} tabIndex={-1} className="content" aria-label="Your account">
      {profile ? <div className="panel">
        <section hidden={page !== 'wallet'} aria-labelledby="wallet-title">
          <h1 id="wallet-title" aria-label="Your wallet">Hi, {profile.username}</h1>
            <section className="wallet-hero" aria-labelledby="personal-wallet-title">
              <div>
              <div className="balance-title"><h2 id="personal-wallet-title">Personal wallet</h2>
                <button type="button" aria-label={masked ? 'Show balances' : 'Hide balances'} onClick={() => setMasked(!masked)}>
                  {masked ? <EyeOff /> : <Eye />}
                </button>
              </div>
              <p className="wallet-balance">{profile.wallet === 'unavailable' ? 'Balance unavailable'
                : profile.wallet ? masked ? '••••••' : euros(profile.wallet.balance) : 'No personal wallet'}</p>
              {profile.wallet === 'unavailable'
                ? <button type="button" className="primary" disabled={busy} onClick={refreshWallet}>Retry wallet balance</button>
                : profile.wallet && <p>Available for transfers and payments</p>}
              </div>
              {profile.role === 'USER' && <div className="wallet-actions">
                <button type="button" disabled={busy} onClick={() => navigate('send')}><ArrowUpRight />Send</button>
                <button type="button" disabled={busy} onClick={() => navigate('requests')}><ArrowDownLeft />{profile.canRequestPayment ? 'Request' : 'Requests'}</button>
                <button type="button" disabled={busy} onClick={() => openBank('DEPOSIT')}><Plus />Add money</button>
                <button type="button" disabled={busy} onClick={() => openBank('WITHDRAWAL')}><Landmark />Withdraw</button>
              </div>}
            </section>
          <div className="wallet-grid">
            <div className="wallet-column">
            <section className="wallet-card transfer-history" aria-labelledby="recent-activity-title">
              <div className="section-heading"><h2 id="recent-activity-title">Recent activity</h2>
                <button type="button" className="text-button" onClick={() => navigate('activity')}>View all</button></div>
              {recent.length ? <ul>{recent.map(item => <li key={item.id}>
                <span className="avatar" aria-hidden="true">{item.name.slice(0, 2).toUpperCase()}</span>
                <div><strong>{item.name}</strong><time dateTime={item.date}>{item.detail} · {transferDate.format(new Date(item.date))}</time></div>
                <strong className={item.amount.startsWith('+') ? 'incoming' : ''}>{item.amount}</strong>
              </li>)}</ul> : <p>No recent payments or transfers.</p>}
            </section>
            <section className="wallet-card wallet-merchants" aria-labelledby="merchant-wallet-title">
              <h2 id="merchant-wallet-title">Merchant balances</h2>
              {profile.merchantBalances === 'unavailable' ? <>
                <p>Merchant balances are unavailable.</p>
                <button type="button" className="text-button" disabled={busy} onClick={refreshWallet}>Retry merchant balances</button>
              </> : profile.merchantBalances.length === 0 ? <p>Redeem a merchant voucher to add your first merchant balance.</p>
                : <ul>{profile.merchantBalances.map(balance => <li className="merchant-wallet" key={balance.merchantId}>
                  <span>{balance.merchantName}<small>Available at {balance.merchantName}</small></span>
                  <strong>{masked ? '••••••' : euros(balance.balance)}</strong>
                </li>)}</ul>}
            </section>
            </div>
            <div className="wallet-column">
            {profile.role === 'USER' && <section className="wallet-card" aria-label="Send again">
              <h2>Send again</h2>
              <div className="contacts">
                <button type="button" disabled={busy} onClick={() => navigate('send')}><span className="avatar"><Plus /></span>New</button>
                {recipients.map(name => <button type="button" key={name} disabled={busy} onClick={() => sendAgain(name)}>
                  <span className="avatar">{name.slice(0, 2).toUpperCase()}</span>{name}
                </button>)}
              </div>
              {!recipients.length && <p>Your recent recipients will appear here.</p>}
            </section>}
            <section className="wallet-card wallet-requests" aria-labelledby="wallet-requests-title">
              <h2 id="wallet-requests-title">Open payment requests</h2>
              {pendingRequests === null ? <p>Payment requests are unavailable.</p>
                : pendingRequests.length ? <>
                  <ul>{pendingRequests.slice(0, 3).map(item => <li key={item.id}>
                    <span>{item.merchantName}<small>{item.description}</small></span><strong>{euros(item.amount)}</strong>
                  </li>)}</ul>
                  <button type="button" className="primary" onClick={() => navigate('requests')}>View payment requests</button>
                </> : <p>You have no payments to review.</p>}
            </section>
            </div>
          </div>
          {profile.role === 'USER' && <VoucherPurchase shops={profile.shops} busy={busy} setBusy={setBusy}
            detailsRef={purchaseDetails} onUseCode={usePurchasedVoucher} />}
          <details className="wallet-voucher wallet-card" ref={redemptionDetails}>
            <summary>Redeem a voucher</summary>
            <form className="voucher-form" onSubmit={redeem}>
              <label htmlFor="voucher-code">Voucher code</label>
              <input ref={redemptionInput} id="voucher-code" name="code" autoComplete="off" spellCheck={false} required
                aria-invalid={Boolean(voucherError)} aria-describedby={voucherError ? 'voucher-redeem-error' : undefined} />
              {voucherError && <p className="field-error" id="voucher-redeem-error" role="alert">{voucherError}</p>}
              <button className="voucher-button" disabled={busy}>Redeem voucher</button>
            </form>
            {voucherMessage && <p role="status">{voucherMessage}</p>}
          </details>
          {profile.role === 'USER' && <CustomerBank busy={busy} setBusy={setBusy} detailsRef={bankDetails}
            kind={bankKind} setKind={setBankKind}
            updateWallet={wallet => setProfile(current => current && { ...current, wallet })} />}
        </section>
        <section hidden={page !== 'send'} aria-labelledby="send-money">
          <h1 id="send-money">{transfer ? 'Review transfer' : 'Send money'}</h1>
          {profile.wallet && profile.wallet !== 'unavailable' &&
            <p className="view-intro">Available in your personal wallet <strong>{euros(profile.wallet.balance)}</strong></p>}
          {transfer && <div className="transfer-review payment-panel">
            <dl className="payment-summary">
              <div><dt>Recipient</dt><dd>{transfer.username}<small>{transfer.recipientId}</small></dd></div>
              <div><dt>Payment source</dt><dd>Personal wallet</dd></div>
              <div><dt>Total</dt><dd className="payment-total">{euros(transfer.amount)}</dd></div>
            </dl>
            <button type="button" className="primary" disabled={busy} onClick={confirmTransfer}>Send {euros(transfer.amount)}</button>
            <button type="button" className="voucher-button" disabled={busy} onClick={() => {
              setTransfer(null)
              setTransferError('')
              requestAnimationFrame(() => transferForm.current?.querySelector('input')?.focus())
            }}>Edit details</button>
          </div>}
          <form ref={transferForm} hidden={!!transfer} className="payment-panel" onSubmit={reviewTransfer}>
            {transferError && !transfer && <div className="error-summary" role="alert">
              <strong>Check your transfer details</strong><p>{transferError}</p>
            </div>}
            <label htmlFor="transfer-recipient">Recipient username or CrowPay ID</label>
            <input id="transfer-recipient" name="recipient" maxLength={50} required spellCheck={false}
              aria-invalid={transferField === 'recipient'} aria-describedby={transferField === 'recipient' ? 'recipient-error' : undefined} />
            {transferField === 'recipient' && <p className="field-error" id="recipient-error">{transferError}</p>}
            <label htmlFor="transfer-amount">Amount (EUR)</label>
            <input id="transfer-amount" name="amount" inputMode="decimal" maxLength={20} required
              aria-invalid={transferField === 'amount'} aria-describedby={transferField === 'amount' ? 'amount-error' : undefined} />
            {transferField === 'amount' && <p className="field-error" id="amount-error">{transferError}</p>}
            <button className="primary" disabled={busy}>Review transfer</button>
          </form>
          {transfer && transferError && <p className="error-summary" role="alert">{transferError}</p>}
        </section>
        <section hidden={page !== 'checkout'}>
        <MerchantCheckout shops={profile.shops} merchantBalances={profile.merchantBalances} wallet={profile.wallet}
          busy={busy} setBusy={setBusy} onReceipt={showReceipt}
          updateBalances={balances => setProfile(current => current && { ...current, ...balances })} />
        </section>
        {page === 'merchant' && <Suspense fallback={<p role="status">Loading merchant area…</p>}>
          <MerchantArea role={profile.role} onMembershipLoaded={updateMerchantRequests} />
        </Suspense>}
        <section hidden={page !== 'requests'}>
        <h1>Payment requests</h1>
        <MerchantPaymentRequests profile={profile} busy={busy} setBusy={setBusy}
          updateProfile={data => setProfile(current => current && { ...current, ...data })}
          updateSent={sentRequests => setProfile(current => current && { ...current, sentRequests })} />
        </section>
        {page === 'activity' && <section aria-labelledby="activity-title">
          <h1 id="activity-title">Activity</h1>
          {profile.merchant && profile.merchant !== 'unavailable' && profile.merchant.status === 'APPROVED' &&
            <button type="button" className="text-button" onClick={() => navigate('merchant')}>View company activity</button>}
          <CustomerActivity />
        </section>}
        {profile.role === 'ADMIN' && <section hidden={page !== 'admin'}><h1>Administration</h1><Administration /></section>}
        <section hidden={page !== 'account'}>
        <h1>Your CrowPay account</h1>
        <dl>{Object.entries({
          Username: profile.username, Email: profile.email, 'CrowPay ID': profile.payflowId,
          Role: profile.role, 'Email status': profile.emailVerified ? 'Verified' : 'Unverified',
        }).map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}</dl>
        <AccountSecurity verified={profile.emailVerified}
          onVerified={() => setProfile(current => current && { ...current, emailVerified: true })}
          onPasswordChanged={() => clearSession('Password changed. Sign in with your new password.')} />
        <AccountPrivacy profile={profile} />
        </section>
        {receipt && <section hidden={page !== 'receipt'} aria-labelledby="receipt-title">
          <p className="payment-success" role="status">
            <CircleCheck className="app-icon" aria-hidden="true" focusable="false" />Payment complete
          </p>
          <h1 id="receipt-title">{receipt.title}</h1>
          <p className="view-intro">{receipt.counterparty}</p>
          <div className="payment-panel">
            <dl className="payment-summary">
              <div><dt>Status</dt><dd>Completed</dd></div>
              <div><dt>Payment source</dt><dd>{receipt.source}</dd></div>
              <div><dt>Reference</dt><dd>{receipt.reference}</dd></div>
            </dl>
            <button type="button" className="primary" onClick={() => navigate('activity')}>View activity</button>
          </div>
        </section>}
        {error && <p role="alert">{error}</p>}
      </div> : accessView !== 'login' ? <AccountAccess key={accessView} view={accessView}
        onBack={() => openAccess('login')} onDone={notice => openAccess('login', notice)} />
        : <form className="panel" onSubmit={submit}>
        <p className="section-label">Account access</p><h1>Sign in</h1>
        <p className="intro">Enter your CrowPay credentials to view your profile.</p>
        {accessNotice && <p role="status">{accessNotice}</p>}
        <label htmlFor="username">Username</label>
        <input id="username" name="username" autoComplete="username" required maxLength={50} />
        <label htmlFor="password">Password</label>
        <div className="password"><input id="password" name="password" type={visible ? 'text' : 'password'}
          autoComplete="current-password" required maxLength={128} />
          <button type="button" onClick={() => setVisible(!visible)} aria-label={visible ? 'Hide password' : 'Show password'}>{visible ? 'Hide' : 'Show'}</button>
        </div>
        {error && <p role="alert">{error}</p>}
        <button className="primary" disabled={busy}>{busy ? 'Please wait…' : 'Sign in'}</button>
        <div className="access-links">
          <button type="button" className="text-button" disabled={busy} onClick={() => openAccess('register')}>Create account</button>
          <button type="button" className="text-button" disabled={busy} onClick={() => openAccess('recover')}>Forgot password?</button>
        </div>
      </form>}
    </main>
    <AppFooter />
    </div>
  </div>
}

export default App

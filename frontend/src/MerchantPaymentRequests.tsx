import { useState, type FormEvent } from 'react'
import { cancelPaymentRequest, confirmPaymentRequest, createPaymentRequest, PaymentRequestConflict,
  refreshPaymentRequests, refreshSentRequests, type PaymentRequest, type Profile } from './services/session'
import MerchantFundingReview from './MerchantFundingReview'
import { euros } from './paymentDisplay'
import type { components } from './services/api.generated'

const requestDate = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'short' })
const statusLabels = { PENDING: 'Pending', COMPLETED: 'Completed', CANCELLED: 'Cancelled' }

type Props = {
  profile: Profile
  busy: boolean
  setBusy: (busy: boolean) => void
  updateProfile: (data: Partial<Pick<Profile, 'wallet' | 'merchantBalances' | 'paymentRequests' | 'merchantHistory'>>) => void
  updateSent: (requests: Profile['sentRequests']) => void
}

export default function MerchantPaymentRequests({ profile, busy, setBusy, updateProfile, updateSent }: Props) {
  const [selected, setSelected] = useState<PaymentRequest | null>(null)
  const [error, setError] = useState('')
  const [message, setMessage] = useState('')
  const [receipt, setReceipt] = useState<components['schemas']['MerchantReceipt'] | null>(null)
  const [cancellation, setCancellation] = useState<components['schemas']['SentRequest'] | null>(null)

  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const data = new FormData(form)
    const customer = String(data.get('customer')).trim()
    const amount = String(data.get('amount')).trim().replace(',', '.')
    const description = String(data.get('description')).trim()
    setError('')
    setMessage('')
    setReceipt(null)
    if (!/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(customer) ||
        !/^\d{1,17}(?:\.\d{1,2})?$/.test(amount) || !/[1-9]/.test(amount) || !description) {
      setError('Enter a customer ID, a positive EUR amount with up to two decimals, and a description.')
      return
    }
    setBusy(true)
    try {
      updateSent(await createPaymentRequest(customer, amount, description))
      form.reset()
      setMessage('Payment request sent.')
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'The payment request could not be created.')
    } finally { setBusy(false) }
  }

  async function refreshSent() {
    setBusy(true)
    setError('')
    try {
      updateSent(await refreshSentRequests())
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Sent requests could not be refreshed.')
    } finally { setBusy(false) }
  }

  async function confirm() {
    if (!selected || busy) return
    setBusy(true)
    setError('')
    try {
      const { receipt, ...updatedProfile } = await confirmPaymentRequest(selected.id)
      updateProfile(updatedProfile)
      setMessage(`Paid ${receipt.amount} EUR to ${selected.merchantName}.`)
      setReceipt(receipt)
      setSelected(null)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'The payment could not be confirmed.')
      if (failure instanceof PaymentRequestConflict) {
        setSelected(null)
        const paymentRequests = await refreshPaymentRequests().catch(() => 'unavailable' as const)
        updateProfile({ paymentRequests })
      }
    } finally { setBusy(false) }
  }

  async function refreshInbox() {
    if (busy) return
    setBusy(true)
    setError('')
    try {
      const paymentRequests = await refreshPaymentRequests()
      updateProfile({ paymentRequests })
      setSelected(null)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Payment requests could not be refreshed.')
    } finally { setBusy(false) }
  }

  async function cancel() {
    if (!cancellation || busy) return
    setBusy(true)
    setError('')
    setMessage('')
    try {
      updateSent(await cancelPaymentRequest(cancellation.id))
      setCancellation(null)
      setMessage('Payment request cancelled.')
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'The request could not be cancelled.')
      if (failure instanceof PaymentRequestConflict) {
        setCancellation(null)
        updateSent(await refreshSentRequests().catch(() => 'unavailable' as const))
      }
    } finally { setBusy(false) }
  }

  return <section className="transfer-history" aria-labelledby="merchant-requests">
    <h2 id="merchant-requests">Payment requests</h2>
    {profile.paymentRequests === 'unavailable' ? <p>Payment requests are unavailable.</p>
      : profile.paymentRequests.length === 0 ? <p>No payment requests yet.</p>
        : <ul>{profile.paymentRequests.map(item => <li key={item.id}>
          <div><strong>{item.merchantName} · {item.amount} EUR</strong><br />{item.description}</div>
          <strong>{statusLabels[item.status]}</strong>
          {item.status === 'PENDING' && <button type="button" className="voucher-button" disabled={busy}
            onClick={() => { setSelected(item); setError(''); setMessage(''); setReceipt(null) }}>Review request</button>}
        </li>)}</ul>}
    <button type="button" className="text-button" disabled={busy} onClick={refreshInbox}>Refresh incoming requests</button>
    {selected && <div className="transfer-review payment-panel">
      <h3>{selected.description}</h3>
      <MerchantFundingReview amount={selected.amount} merchantId={selected.merchantId} merchantName={selected.merchantName}
        merchantBalances={profile.merchantBalances} wallet={profile.wallet} />
      {error && <p className="error-summary" role="alert">{error}</p>}
      <div className="payment-actions">
        <button type="button" className="primary" disabled={busy} onClick={confirm}>{busy ? 'Confirming payment…' : `Pay ${euros(selected.amount)}`}</button>
        <button type="button" className="voucher-button" disabled={busy}
          onClick={() => { setSelected(null); setError('') }}>Cancel</button>
      </div>
    </div>}
    {profile.canRequestPayment && <form onSubmit={create}>
      <label htmlFor="request-customer">Customer CrowPay ID</label>
      <input id="request-customer" name="customer" required maxLength={36} />
      <label htmlFor="request-amount">Requested amount (EUR)</label>
      <input id="request-amount" name="amount" inputMode="decimal" required maxLength={20} />
      <label htmlFor="request-description">Description</label>
      <input id="request-description" name="description" required maxLength={160} />
      <button className="voucher-button" disabled={busy}>Send payment request</button>
    </form>}
    {profile.canRequestPayment && <section className="transfer-history" aria-labelledby="merchant-sent-requests">
      <h2 id="merchant-sent-requests">Sent payment requests</h2>
      {profile.sentRequests === 'unavailable' ? <p>Sent requests are unavailable.</p>
        : profile.sentRequests.length === 0 ? <p>No requests sent yet.</p>
          : <ul>{profile.sentRequests.map(item => <li key={item.id}>
            <div><strong>{item.customerName} · {item.amount} EUR</strong><br />{item.description}
              <time dateTime={item.createdAt}>Sent {requestDate.format(new Date(item.createdAt))}</time>
              {item.paidAt && <time dateTime={item.paidAt}>Paid {requestDate.format(new Date(item.paidAt))}</time>}
              {item.cancelledAt && <time dateTime={item.cancelledAt}>Cancelled {requestDate.format(new Date(item.cancelledAt))}</time>}
            </div>
            <strong>{statusLabels[item.status]}</strong>
            {item.status === 'PENDING' && <button type="button" className="voucher-button" disabled={busy}
              onClick={() => { setCancellation(item); setError(''); setMessage(''); setReceipt(null) }}>Cancel request</button>}
          </li>)}</ul>}
      <button type="button" className="voucher-button" disabled={busy} onClick={refreshSent}>Refresh sent requests</button>
    </section>}
    {cancellation && <section className="payment-panel" aria-label="Cancellation review">
      <h3>Cancel payment request?</h3>
      <p>{cancellation.customerName} · {euros(cancellation.amount)} · {cancellation.description}</p>
      <div className="payment-actions">
        <button type="button" className="primary" disabled={busy} onClick={() => void cancel()}>Confirm cancellation</button>
        <button type="button" className="voucher-button" disabled={busy} onClick={() => setCancellation(null)}>Keep request</button>
      </div>
    </section>}
    {error && !selected && <p role="alert">{error}</p>}
    {message && <p role="status">{message}</p>}
    {receipt && <dl className="payment-summary payment-reference">
      <div><dt>Merchant credit paid</dt><dd>{euros(receipt.merchantCredit)}</dd></div>
      <div><dt>Personal wallet paid</dt><dd>{euros(receipt.walletAmount)}</dd></div>
      <div><dt>Reference</dt><dd><code>{receipt.paymentId}</code></dd></div>
    </dl>}
  </section>
}

import { useState, type FormEvent } from 'react'
import { euros } from './paymentDisplay'
import { adminRequest } from './services/session'
import type { components, operations } from './services/api.generated'

type Recipient = operations['findManualCreditRecipient']['responses'][200]['content']['application/json']
type Input = operations['createManualCredit']['requestBody']['content']['application/json']
type Receipt = components['schemas']['ManualCreditReceipt']

export default function ManualCredit() {
  const [draft, setDraft] = useState<{ recipient: Recipient; input: Input } | null>(null)
  const [receipt, setReceipt] = useState<Receipt | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [retryOnly, setRetryOnly] = useState(false)

  async function review(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy) return
    const fields = new FormData(event.currentTarget)
    const query = String(fields.get('recipient')).trim()
    const amount = String(fields.get('amount')).trim().replace(',', '.')
    const reason = String(fields.get('reason')).trim()
    setError('')
    if (!query || !/^\d{1,17}(?:\.\d{1,2})?$/.test(amount) || !/[1-9]/.test(amount) || !reason) {
      setError('Enter an exact recipient, a positive EUR amount with up to two decimals, and a reason.')
      return
    }
    setBusy(true)
    try {
      const recipient = await adminRequest('manual-credits/recipient?' + new URLSearchParams({ query })) as Recipient
      setDraft({ recipient, input: { requestId: crypto.randomUUID(), recipientId: recipient.recipientId, amount, reason } })
      setReceipt(null)
    } catch (failure) {
      setError(failure instanceof Error && failure.message.includes('HTTP 404')
        ? 'No eligible personal wallet matches that username or CrowPay ID.' : 'The recipient could not be verified.')
    } finally { setBusy(false) }
  }

  async function confirm() {
    if (!draft || busy) return
    setBusy(true)
    setError('')
    try {
      setReceipt(await adminRequest('manual-credits', 'POST', draft.input) as Receipt)
      setDraft(null)
    } catch (failure) {
      const noRecipient = failure instanceof Error && failure.message.includes('HTTP 404')
      setRetryOnly(!noRecipient)
      setError(noRecipient ? 'The recipient is no longer eligible for this credit.'
        : 'The credit could not be confirmed. Retry this confirmation to keep the same request ID.')
    } finally { setBusy(false) }
  }

  return <details className="wallet-card ledger-reconciliation">
    <summary>Manual credit</summary>
    <p>Credit simulated funds to a personal wallet.</p>
    <form hidden={Boolean(draft || receipt)} onSubmit={review}>
      <label htmlFor="manual-credit-recipient">Customer username or CrowPay ID</label>
      <input id="manual-credit-recipient" name="recipient" maxLength={50} required />
      <label htmlFor="manual-credit-amount">Credit amount (EUR)</label>
      <input id="manual-credit-amount" name="amount" inputMode="decimal" maxLength={20} required />
      <label htmlFor="manual-credit-reason">Reason for credit</label>
      <input id="manual-credit-reason" name="reason" maxLength={160} required />
      <button className="primary" disabled={busy}>Review credit</button>
    </form>
    {draft && <section className="payment-panel" aria-label="Credit review">
      <dl className="payment-summary">
        <div><dt>Recipient</dt><dd>{draft.recipient.username}<small>{draft.recipient.recipientId}</small></dd></div>
        <div><dt>Amount</dt><dd>{euros(draft.input.amount)}</dd></div>
        <div><dt>Reason</dt><dd>{draft.input.reason}</dd></div>
      </dl>
      <div className="payment-actions">
        <button type="button" className="primary" disabled={busy}
          onClick={() => void confirm()}>Confirm credit of {euros(draft.input.amount)}</button>
        {!retryOnly && <button type="button" className="voucher-button" disabled={busy}
          onClick={() => { setError(''); setDraft(null) }}>Edit credit</button>}
      </div>
    </section>}
    {receipt && <section className="payment-panel" aria-label="Credit receipt">
      <p role="status">{euros(receipt.amount)} credited to {receipt.username}.</p>
      <p className="payment-reference">Ledger reference <code>{receipt.postingId}</code></p>
      <button type="button" className="text-button" onClick={event => {
        event.currentTarget.closest('details')?.querySelector('form')?.reset()
        setRetryOnly(false)
        setReceipt(null)
      }}>Start another credit</button>
    </section>}
    {error && <p className="field-error" role="alert">{error}</p>}
  </details>
}

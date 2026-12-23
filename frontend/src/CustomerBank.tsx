import { useEffect, useRef, useState, type FormEvent, type RefObject } from 'react'
import { euros } from './paymentDisplay'
import { loadCustomerBank, moveCustomerBankFunds, startCustomerBankVerification, verifyCustomerBank,
  type Profile } from './services/session'
import type { components } from './services/api.generated'

type Account = components['schemas']['CustomerBankAccount']
type Transaction = components['schemas']['CustomerBankTransaction']
const dateTime = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'short' })

export default function CustomerBank({ busy, setBusy, updateWallet, detailsRef, kind, setKind }: {
  detailsRef: RefObject<HTMLDetailsElement | null>
  kind: Transaction['kind']
  setKind: (kind: Transaction['kind']) => void
  busy: boolean
  setBusy: (busy: boolean) => void
  updateWallet: (wallet: Profile['wallet']) => void
}) {
  const [open, setOpen] = useState(false)
  const [revision, setRevision] = useState(0)
  const [account, setAccount] = useState<Account | null>(null)
  const [code, setCode] = useState('')
  const [receipt, setReceipt] = useState<Transaction | null>(null)
  const [error, setError] = useState('')
  const attempt = useRef<{ requestId: string; kind: Transaction['kind']; amount: string } | null>(null)

  useEffect(() => {
    if (!open) return
    let active = true
    loadCustomerBank().then(value => {
      if (active) setAccount(value)
    }).catch(() => {
      if (active) setError('Could not load the demo bank account.')
    })
    return () => { active = false }
  }, [open, revision])

  async function run(action: () => Promise<void>) {
    if (busy) return
    setBusy(true)
    setError('')
    try { await action() }
    catch (failure) { setError(failure instanceof Error ? failure.message : 'The bank simulation failed.') }
    finally { setBusy(false) }
  }

  function verify(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const value = String(new FormData(event.currentTarget).get('code')).trim()
    void run(async () => {
      await verifyCustomerBank(value)
      setAccount(current => current && { ...current, verified: true })
      setCode('')
    })
  }

  function move(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const fields = new FormData(form)
    const raw = String(fields.get('amount')).trim().replace(',', '.')
    if (!/^\d{1,17}(?:\.\d{1,2})?$/.test(raw) || !/[1-9]/.test(raw)) {
      setError('Enter an amount above zero with up to two decimal places.')
      return
    }
    const kind = fields.get('kind') === 'WITHDRAWAL' ? 'WITHDRAWAL' : 'DEPOSIT'
    const [whole, fraction = ''] = raw.split('.')
    const amount = BigInt(whole).toString() + '.' + fraction.padEnd(2, '0')
    void run(async () => {
      if (attempt.current?.amount !== amount || attempt.current.kind !== kind) {
        attempt.current = { requestId: crypto.randomUUID(), kind, amount }
      }
      const result = await moveCustomerBankFunds(attempt.current)
      attempt.current = null
      setReceipt(result.receipt)
      updateWallet(result.wallet)
      setAccount(current => current && { ...current, transactions: [
        result.receipt, ...current.transactions.filter(item => item.postingId !== result.receipt.postingId),
      ].slice(0, 25) })
      form.reset()
    })
  }

  return <details ref={detailsRef} className="wallet-card wallet-voucher" onToggle={event => {
    setOpen(event.currentTarget.open)
    setError('')
  }}>
    <summary>Simulated personal bank account</summary>
    {error && <p role="alert" className="field-error">{error}</p>}
    {!account && (error ? <button type="button" className="voucher-button" onClick={() => {
      setError('')
      setRevision(value => value + 1)
    }}>Retry bank account</button> : <p role="status">Loading demo account…</p>)}
    {account && <>
      <p><strong>{account.name}</strong> · {account.verified ? 'Verified' : 'Unverified'}</p>
      <p>Transactions use fictional funds. No bank details are required.</p>
      {!account.verified ? <>
        <button type="button" className="voucher-button" disabled={busy} onClick={() => void run(async () => {
          setCode((await startCustomerBankVerification()).code)
        })}>{code ? 'Generate a new bank test code' : 'Generate bank test code'}</button>
        {code && <form onSubmit={verify}>
          <p>Bank test code <code className="payment-reference">{code}</code></p>
          <label htmlFor="customer-bank-code">Bank verification code</label>
          <input id="customer-bank-code" name="code" autoComplete="off" spellCheck={false} required maxLength={32} />
          <button className="primary" disabled={busy}>Verify personal bank account</button>
        </form>}
      </> : <form onSubmit={move}>
        <label htmlFor="customer-bank-kind">Bank transaction</label>
        <select id="customer-bank-kind" name="kind" value={kind}
          onChange={event => setKind(event.target.value === 'WITHDRAWAL' ? 'WITHDRAWAL' : 'DEPOSIT')}>
          <option value="DEPOSIT">Deposit into personal wallet</option>
          <option value="WITHDRAWAL">Withdraw to demo bank account</option>
        </select>
        <label htmlFor="customer-bank-amount">Bank amount (EUR)</label>
        <input id="customer-bank-amount" name="amount" inputMode="decimal" maxLength={20} required />
        <button className="primary" disabled={busy}>Simulate bank transaction</button>
      </form>}
      {receipt && <p role="status">Bank transaction booked for {euros(receipt.amount)}.</p>}
      <section className="transfer-history" aria-labelledby="customer-bank-history">
        <h2 id="customer-bank-history">Personal bank transaction history</h2>
        {account.transactions.length === 0 ? <p>No bank transactions yet.</p> : <ul>
          {account.transactions.map(item => <li key={item.postingId}>
            <div><strong>{item.kind === 'DEPOSIT' ? 'Bank deposit' : 'Bank withdrawal'}</strong>
              <time dateTime={item.createdAt}>{dateTime.format(new Date(item.createdAt))}</time>
              <small>Ledger reference <code>{item.postingId}</code></small>
            </div>
            <strong>{item.kind === 'DEPOSIT' ? '+' : '−'}{euros(item.amount)}</strong>
          </li>)}
        </ul>}
      </section>
    </>}
  </details>
}

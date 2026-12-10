import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Alert, Button, Card, Tag } from 'antd'
import { CreditCard } from 'lucide-react'
import { confirmMerchantPayoutAccount, createMerchantPayout, loadMerchantPayoutAccount,
  startMerchantPayoutVerification } from './services/session'
import type { components } from './services/api.generated'
import { euros } from './paymentDisplay'

type Api = components['schemas']

export default function MerchantPayout({ onPaid }: { onPaid: () => Promise<void> }) {
  const [account, setAccount] = useState<Api['MerchantPayoutAccount'] | null>(null)
  const [code, setCode] = useState('')
  const [receipt, setReceipt] = useState<Api['MerchantPayoutReceipt'] | null>(null)
  const [amount, setAmount] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [detailError, setDetailError] = useState<'holder' | 'iban' | null>(null)
  const attempt = useRef<{ id: string; amount: string } | null>(null)

  useEffect(() => {
    let active = true
    loadMerchantPayoutAccount().then(result => {
      if (active) setAccount(result)
    }).catch(() => {
      if (active) setError('The demo account could not be loaded. Reopen the Merchant area to retry.')
    })
    return () => { active = false }
  }, [])

  async function run(action: () => Promise<void>) {
    if (busy) return
    setBusy(true)
    setError('')
    try { await action() }
    catch (failure) { setError(failure instanceof Error ? failure.message : 'The demo payout failed.') }
    finally { setBusy(false) }
  }

  function requestCode(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!account) return
    const form = new FormData(event.currentTarget)
    const accountHolder = String(form.get('accountHolder')).trim()
    const iban = String(form.get('iban')).replace(/\s/g, '').toUpperCase()
    setError('')
    const invalid = accountHolder.toLowerCase() !== account.accountHolder.toLowerCase() ? 'holder'
      : iban !== account.iban.replace(/\s/g, '') ? 'iban' : null
    setDetailError(invalid)
    if (invalid) {
      document.getElementById(`payout-${invalid}`)?.focus()
      return
    }
    void run(async () => {
      setCode((await startMerchantPayoutVerification(accountHolder, iban)).code)
      requestAnimationFrame(() => document.getElementById('payout-verification')?.focus())
    })
  }

  function verify(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const value = String(new FormData(event.currentTarget).get('code')).trim().toLowerCase()
    void run(async () => {
      setAccount(await confirmMerchantPayoutAccount(value))
      setCode('')
      requestAnimationFrame(() => document.getElementById('payout-amount')?.focus())
    })
  }

  function payout(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const value = amount.trim().replace(',', '.')
    if (!/^\d{1,17}(?:\.\d{1,2})?$/.test(value) || !/[1-9]/.test(value)) {
      setError('Enter an amount above zero with up to two decimal places.')
      return
    }
    const [whole, fraction = ''] = value.split('.')
    const normalized = BigInt(whole).toString() + '.' + fraction.padEnd(2, '0')
    void run(async () => {
      if (attempt.current?.amount !== normalized) attempt.current = { id: crypto.randomUUID(), amount: normalized }
      setReceipt(await createMerchantPayout(attempt.current.id, normalized))
      attempt.current = null
      setAmount('')
      await onPaid()
    })
  }

  const step = account?.verified ? 'Payout' : code ? 'Verification' : 'Account details'

  return <Card className="merchant-payout" title="Simulated bank account and payouts">
    <p>Use only the fictional account details printed on the demo bank card.</p>
    {!account && error && <Alert type="error" showIcon title={error} />}
    {!account && !error && <p role="status" className="loading-card">Loading demo bank account…</p>}
    {account && <>
      <p><strong>{account.name}</strong> <Tag color={account.verified ? 'green' : 'gold'}>
        {account.verified ? 'Verified' : 'Unverified'}
      </Tag></p>
      <div className="merchant-payout-layout">
        <section className="demo-bank-card" aria-label="Demo bank card">
          <div className="demo-bank-card-heading">
            <strong>CrowPay Demo Bank</strong>
            <CreditCard className="app-icon" aria-hidden="true" focusable="false" />
          </div>
          <dl>
            <div><dt>Account holder</dt><dd>{account.accountHolder}</dd></div>
            <div><dt>Demo IBAN</dt><dd><code>{account.iban}</code></dd></div>
          </dl>
        </section>
        <div className="payout-workflow">
          <ol className="payout-steps" aria-label="Payout steps">
            {['Account details', 'Verification', 'Payout'].map(label =>
              <li key={label} aria-current={label === step ? 'step' : undefined}>{label}</li>)}
          </ol>
          {error && <Alert type="error" showIcon title={error} />}
          {!account.verified && <>
            <form onSubmit={requestCode} hidden={!!code}>
              <label htmlFor="payout-holder">Account holder</label>
              <input id="payout-holder" name="accountHolder" autoComplete="off" maxLength={80} required
                aria-invalid={detailError === 'holder'} aria-describedby={detailError === 'holder' ? 'payout-holder-error' : undefined} />
              {detailError === 'holder' && <p id="payout-holder-error" role="alert" className="field-error">
                Enter the account holder exactly as shown on the demo card.
              </p>}
              <label htmlFor="payout-iban">Demo IBAN</label>
              <input id="payout-iban" name="iban" autoComplete="off" autoCapitalize="characters" spellCheck={false}
                maxLength={40} required aria-invalid={detailError === 'iban'}
                aria-describedby={detailError === 'iban' ? 'payout-iban-error' : undefined} />
              {detailError === 'iban' && <p id="payout-iban-error" role="alert" className="field-error">
                Enter the IBAN exactly as shown on the demo card.
              </p>}
              <Button type="primary" htmlType="submit" loading={busy}>
                Generate test verification code
              </Button>
            </form>
            {code && <form onSubmit={verify}>
              <p className="payment-projection">Simulated verification code <code>{code}</code></p>
              <label htmlFor="payout-verification">Test verification code</label>
              <input id="payout-verification" name="code" autoComplete="off" maxLength={8} required />
              <div className="payment-actions">
                <Button type="primary" htmlType="submit" loading={busy}>Verify demo account</Button>
                <button type="button" className="text-button" disabled={busy} onClick={() => {
                  setCode('')
                  setError('')
                  requestAnimationFrame(() => document.getElementById('payout-holder')?.focus())
                }}>Back to account details</button>
              </div>
            </form>}
          </>}
          {account.verified && <form onSubmit={payout}>
            <label htmlFor="payout-amount">Payout amount (EUR)</label>
            <input id="payout-amount" value={amount} onChange={event => setAmount(event.target.value)}
              inputMode="decimal" maxLength={20} autoComplete="off" required />
            <Button type="primary" htmlType="submit" loading={busy}>Simulate payout</Button>
          </form>}
          {receipt && <p role="status">Simulated payout of {euros(receipt.amount)} booked. Receipt <code>{receipt.postingId}</code></p>}
        </div>
      </div>
    </>}
  </Card>
}

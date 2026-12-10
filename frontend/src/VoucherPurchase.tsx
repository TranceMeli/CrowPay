import { useState, type FormEvent, type RefObject } from 'react'
import { Copy } from 'lucide-react'
import { simulateVoucherPurchase, type Profile } from './services/session'
import { euros } from './paymentDisplay'

const amounts = [10, 25, 50, 100] as const
const topUp = 'crowpay'

export default function VoucherPurchase({ shops, busy, setBusy, onUseCode, detailsRef }: {
  shops: Profile['shops']
  busy: boolean
  setBusy: (busy: boolean) => void
  onUseCode: (code: string) => void
  detailsRef: RefObject<HTMLDetailsElement | null>
}) {
  const [amount, setAmount] = useState<(typeof amounts)[number]>(10)
  const [destination, setDestination] = useState(topUp)
  const [result, setResult] = useState<{ code: string; label: string; amount: string; expiresAt: string } | null>(null)
  const [error, setError] = useState('')
  const [copyMessage, setCopyMessage] = useState('')
  const availableShops = Array.isArray(shops) ? shops : []
  const shop = availableShops.find(item => item.id === destination)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy || result || (destination !== topUp && !shop)) return

    setError('')
    setBusy(true)
    try {
      const voucher = await simulateVoucherPurchase(shop
        ? { amount, kind: 'MERCHANT', merchantId: shop.id }
        : { amount, kind: 'TOP_UP' })
      setResult({ code: voucher.code, label: shop?.name ?? 'Personal wallet', amount: voucher.amount, expiresAt: voucher.expiresAt })
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not simulate the voucher purchase.')
    } finally { setBusy(false) }
  }

  async function copyCode(code: string) {
    try {
      await navigator.clipboard.writeText(code)
      setCopyMessage('Code copied.')
    } catch {
      setCopyMessage('Could not copy automatically. Select the code and copy it manually.')
    }
  }

  return <details className="wallet-voucher wallet-card" ref={detailsRef}>
    <summary>Get a voucher</summary>
    {result ? <div className="voucher-result">
      <p role="status">{euros(result.amount)} voucher created for {result.label}. Redeem the code to add the balance.</p>
      <div className="voucher-code-panel">
        <div className="voucher-code-heading">
          <strong>Voucher code</strong>
          <button type="button" className="voucher-button voucher-copy" onClick={() => void copyCode(result.code)}>
            <Copy className="app-icon" aria-hidden="true" focusable="false" />Copy code
          </button>
        </div>
        <code className="voucher-code">{result.code}</code>
        {copyMessage && <p className="voucher-copy-message" role="status">{copyMessage}</p>}
      </div>
      <p>Expires on {new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium' }).format(new Date(result.expiresAt))}.</p>
      <div className="voucher-actions">
        <button type="button" className="voucher-button" disabled={busy} onClick={() => onUseCode(result.code)}>
          Use code in redemption form
        </button>
        <button type="button" className="text-button" disabled={busy} onClick={() => {
          setResult(null)
          setCopyMessage('')
        }}>Get another voucher</button>
      </div>
    </div> : <div className="voucher-purchase-grid"><form onSubmit={submit}>
      <p>Simulate a purchase to create a single-use voucher. No real money is charged.</p>
      <label htmlFor="voucher-destination">Voucher destination</label>
      <select id="voucher-destination" value={destination} disabled={busy}
        onChange={event => setDestination(event.target.value)}>
        <option value={topUp}>CrowPay personal wallet</option>
        {availableShops.length > 0 && <optgroup label="Merchant credit">
          {availableShops.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
        </optgroup>}
      </select>
      {shops === 'unavailable' && <p>Merchant vouchers are temporarily unavailable.</p>}
      <fieldset className="voucher-amounts" disabled={busy}>
        <legend>Voucher amount</legend>
        <div className="voucher-amount-grid">
          {amounts.map(value => <label key={value} className="voucher-amount-card">
            <input type="radio" name="voucher-amount" value={value}
              checked={amount === value} onChange={() => setAmount(value)} />
            <span>€{value}</span>
          </label>)}
        </div>
      </fieldset>
      {error && <p role="alert" className="field-error">{error}</p>}
      <button className="primary" disabled={busy || (destination !== topUp && !shop)}>
        {busy ? 'Creating voucher…' : 'Simulate purchase'}
      </button>
    </form>
      <aside className="voucher-preview" aria-labelledby="voucher-preview-heading">
        <h3 id="voucher-preview-heading">Voucher summary</h3>
        <dl className="payment-summary">
          <div><dt>Destination</dt><dd>{shop?.name ?? 'Personal wallet'}</dd></div>
          <div><dt>Credit</dt><dd>{euros(amount.toString())}</dd></div>
          <div><dt>Validity</dt><dd>30 days</dd></div>
        </dl>
        <p>Credit is added when you redeem the code.</p>
      </aside>
    </div>}
  </details>
}

import { useState, type FormEvent } from 'react'
import { payMerchant, type Profile } from './services/session'
import { euros, type PaymentReceipt } from './paymentDisplay'
import MerchantFundingReview from './MerchantFundingReview'

type Props = {
  shops: Profile['shops']
  merchantBalances: Profile['merchantBalances']
  wallet: Profile['wallet']
  busy: boolean
  setBusy: (busy: boolean) => void
  updateBalances: (balances: Pick<Profile, 'wallet' | 'merchantBalances' | 'merchantHistory'>) => void
  onReceipt: (receipt: PaymentReceipt) => void
}

export default function MerchantCheckout({ shops, merchantBalances, wallet, busy, setBusy, updateBalances, onReceipt }: Props) {
  const [draft, setDraft] = useState<{ id: string; shop: { id: string; name: string }; amount: string } | null>(null)
  const [error, setError] = useState('')
  const [amountError, setAmountError] = useState(false)

  function review(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    const amount = String(fields.get('amount')).trim().replace(',', '.')
    const shop = Array.isArray(shops) && shops.find(item => item.id === fields.get('shop'))
    setError('')
    setAmountError(false)
    if (!shop) return
    if (!/^\d{1,17}(?:\.\d{1,2})?$/.test(amount) || !/[1-9]/.test(amount)) {
      setError('Enter a positive amount with up to two decimal places.')
      setAmountError(true)
      event.currentTarget.querySelector<HTMLInputElement>('[name=amount]')?.focus()
      return
    }
    setDraft({ id: crypto.randomUUID(), shop, amount })
  }

  async function confirm() {
    if (!draft || busy) return
    setBusy(true)
    setError('')
    try {
      const result = await payMerchant(draft.id, draft.shop.id, draft.amount)
      updateBalances({ wallet: result.wallet, merchantBalances: result.merchantBalances, merchantHistory: result.merchantHistory })
      onReceipt({ title: `${euros(result.amount)} paid`, counterparty: draft.shop.name,
        source: `${euros(result.merchantCredit)} merchant credit + ${euros(result.walletAmount)} personal wallet`,
        reference: result.paymentId })
      setDraft(null)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'The payment could not be confirmed.')
    } finally {
      setBusy(false)
    }
  }

  return <section aria-labelledby="merchant-checkout">
    <h1 id="merchant-checkout">{draft ? 'Review payment' : 'Pay a merchant'}</h1>
    {shops === 'unavailable' ? <p>Merchants are unavailable.</p> : shops.length === 0 ? <p>No merchants available.</p>
      : <>
      {draft && <div className="transfer-review payment-panel">
        <MerchantFundingReview amount={draft.amount} merchantId={draft.shop.id} merchantName={draft.shop.name}
          merchantBalances={merchantBalances} wallet={wallet} />
        {error && <p className="error-summary" role="alert">{error}</p>}
        <div className="payment-actions">
          <button type="button" className="primary" disabled={busy} onClick={confirm}>
            {busy ? 'Confirming payment…' : `Pay ${euros(draft.amount)}`}
          </button>
          <button type="button" className="voucher-button" disabled={busy} onClick={() => {
            setDraft(null)
            setError('')
            requestAnimationFrame(() => document.getElementById('checkout-amount')?.focus())
          }}>Edit details</button>
        </div>
      </div>}
      <form hidden={!!draft} className="payment-panel" onSubmit={review}>
        {error && !draft && <div role="alert" className="error-summary"><strong>Check your payment details</strong><p>{error}</p></div>}
        <label htmlFor="checkout-shop">Merchant</label>
        <select id="checkout-shop" name="shop" required defaultValue="">
          <option value="" disabled>Select a merchant</option>
          {shops.map(shop => <option key={shop.id} value={shop.id}>{shop.name}</option>)}
        </select>
        <label htmlFor="checkout-amount">Payment amount (EUR)</label>
        <input id="checkout-amount" name="amount" inputMode="decimal" maxLength={20} required
          aria-invalid={amountError} aria-describedby={amountError ? 'checkout-amount-error' : undefined} />
        {amountError && <p className="field-error" id="checkout-amount-error">{error}</p>}
        <button className="primary" disabled={busy}>Review payment</button>
      </form></>}
  </section>
}

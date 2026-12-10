import { euros, fundingSplit } from './paymentDisplay'
import type { Profile } from './services/session'

export default function MerchantFundingReview({ amount, merchantId, merchantName, merchantBalances, wallet }: {
  amount: string
  merchantId: string
  merchantName: string
  merchantBalances: Profile['merchantBalances']
  wallet: Profile['wallet']
}) {
  const credit = Array.isArray(merchantBalances)
    ? merchantBalances.find(balance => balance.merchantId === merchantId)?.balance ?? '0.00' : null
  const estimate = credit === null ? null : fundingSplit(amount, credit, wallet && wallet !== 'unavailable' ? wallet.balance : null)

  return <>
    <dl className="payment-summary">
      <div><dt>Payee</dt><dd>{merchantName}</dd></div>
      {estimate ? <>
        <div><dt>{merchantName} credit</dt><dd>{euros(estimate.credit)}</dd></div>
        <div><dt>Personal wallet</dt><dd>{euros(estimate.wallet)}</dd></div>
      </> : <div><dt>Payment source</dt><dd>Merchant credit first, then personal wallet</dd></div>}
      <div><dt>Fee</dt><dd>€0.00</dd></div>
      <div><dt>Total</dt><dd className="payment-total">{euros(amount)}</dd></div>
    </dl>
    {estimate?.remaining != null &&
      <p className="payment-projection">Estimated personal balance after payment <strong>{euros(estimate.remaining)}</strong></p>}
    {estimate?.insufficient && <p className="payment-projection">Your last loaded balances may not cover this payment.</p>}
    {!estimate && <small className="view-intro">The balance breakdown is unavailable. CrowPay will check your funds when you confirm.</small>}
  </>
}

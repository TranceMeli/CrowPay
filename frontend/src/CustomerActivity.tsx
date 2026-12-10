import TransactionHistory from './TransactionHistory'
import { euros } from './paymentDisplay'
import { loadCustomerActivity } from './services/session'
import type { components } from './services/api.generated'

type Entry = components['schemas']['CustomerActivityEntry']
const kinds = [
  ['TRANSFER', 'Transfers'], ['PAYMENT', 'Merchant payments'], ['VOUCHER', 'Voucher redemptions'],
  ['BANK', 'Bank transactions'], ['ADMIN_CREDIT', 'Admin credits'],
] as const
const dateTime = new Intl.DateTimeFormat('en-GB', { timeZone: 'UTC', dateStyle: 'medium', timeStyle: 'short' })

function ActivityEntry({ entry }: { entry: Entry }) {
  const incoming = entry.direction === 'INCOMING'
  const name = {
    TRANSFER: incoming ? 'Received transfer' : 'Sent transfer',
    PAYMENT: 'Merchant payment',
    VOUCHER: 'Voucher redeemed',
    BANK: incoming ? 'Bank deposit' : 'Bank withdrawal',
    ADMIN_CREDIT: 'Admin credit',
  }[entry.kind]
  return <details className="merchant-transaction">
    <summary>
      <span><strong>{name}</strong><small>{entry.counterparty}</small>
        <time dateTime={entry.createdAt}>{dateTime.format(new Date(entry.createdAt))} UTC</time></span>
      <strong className={incoming ? 'transaction-credit' : undefined}>
        {incoming ? '+' : '−'}{euros(entry.amount)}
      </strong>
    </summary>
    <dl className="payment-summary">
      <div><dt>{incoming ? 'Source' : 'Destination'}</dt><dd>{entry.counterparty}</dd></div>
      <div><dt>Amount</dt><dd>{euros(entry.amount)}</dd></div>
      {entry.description && <div><dt>Description</dt><dd>{entry.description}</dd></div>}
      {entry.walletAmount !== null && <div><dt>Paid from personal wallet</dt><dd>{euros(entry.walletAmount)}</dd></div>}
      {entry.merchantCredit !== null && <div><dt>Paid from merchant credit</dt><dd>{euros(entry.merchantCredit)}</dd></div>}
      <div><dt>{entry.kind === 'PAYMENT' ? 'Payment reference' : 'Ledger reference'}</dt><dd><code>{entry.reference}</code></dd></div>
      {entry.walletPostingId && <div><dt>Personal wallet posting</dt><dd><code>{entry.walletPostingId}</code></dd></div>}
      {entry.restrictedPostingId && <div><dt>Merchant credit posting</dt><dd><code>{entry.restrictedPostingId}</code></dd></div>}
    </dl>
  </details>
}

export default function CustomerActivity() {
  return <TransactionHistory load={loadCustomerActivity} kinds={kinds} label="Personal transactions"
    renderEntry={entry => <ActivityEntry entry={entry} />} />
}

import TransactionHistory from './TransactionHistory'
import { euros } from './paymentDisplay'
import { loadMerchantTransactions } from './services/session'
import type { components } from './services/api.generated'

type Entry = components['schemas']['MerchantTransaction']
const dateTime = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'UTC', dateStyle: 'medium', timeStyle: 'short',
})

function TransactionRow({ entry }: { entry: Entry }) {
  const deposit = entry.kind === 'PAYMENT'
  const kind = deposit ? 'Payment received' : 'Simulated payout'
  return <details className="merchant-transaction">
      <summary>
        <span><strong>{kind}</strong><small>{entry.counterparty}</small>
          <time dateTime={entry.createdAt}>{dateTime.format(new Date(entry.createdAt))} UTC</time></span>
        <strong className={deposit ? 'transaction-credit' : undefined}>
          {deposit ? '+' : '−'}{euros(entry.amount)}
        </strong>
      </summary>
      <dl className="payment-summary">
        <div><dt>{deposit ? 'Customer' : 'Destination'}</dt><dd>{entry.counterparty}</dd></div>
        <div><dt>Amount</dt><dd>{euros(entry.amount)}</dd></div>
        {entry.description && <div><dt>Description</dt><dd>{entry.description}</dd></div>}
        <div><dt>{deposit ? 'Payment reference' : 'Ledger reference'}</dt><dd><code>{entry.reference}</code></dd></div>
        {entry.walletPostingId && <div><dt>Personal wallet posting</dt><dd><code>{entry.walletPostingId}</code></dd></div>}
        {entry.restrictedPostingId && <div><dt>Merchant credit posting</dt><dd><code>{entry.restrictedPostingId}</code></dd></div>}
      </dl>
  </details>
}

const kinds = [['PAYMENT', 'Payments received'], ['PAYOUT', 'Simulated payouts']] as const

export default function MerchantTransactions({ revision }: { revision: number }) {
  return <TransactionHistory revision={revision} load={loadMerchantTransactions}
    kinds={kinds} label="Company transactions" renderEntry={entry => <TransactionRow entry={entry} />} />
}

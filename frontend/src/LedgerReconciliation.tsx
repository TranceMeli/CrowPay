import { useEffect, useRef, useState } from 'react'
import { adminRequest } from './services/session'
import type { components } from './services/api.generated'
import { euros } from './paymentDisplay'

type Api = components['schemas']
type Balance = Api['ReconciledBalance']
type Report = Api['LedgerReconciliationReport']
type Detail = Api['LedgerReconciliationDetail']

const labels = { PERSONAL: 'Personal wallet', COMPANY: 'Company wallet', MERCHANT_CREDIT: 'Merchant credit' }
const pageSize = 25
const dateTime = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'short' })

function showAmount(amount: string | null) {
  if (amount === null) return 'Unavailable'
  return amount.startsWith('-') ? '−' + euros(amount.slice(1)) : euros(amount)
}

export default function LedgerReconciliation() {
  const [report, setReport] = useState<Report | null>(null)
  const [detail, setDetail] = useState<Detail | null>(null)
  const [offset, setOffset] = useState(0)
  const [entryOffset, setEntryOffset] = useState(0)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [discrepanciesOnly, setDiscrepanciesOnly] = useState(false)
  const heading = useRef<HTMLHeadingElement>(null)
  const returnTo = useRef<string | null>(null)
  const selectedId = detail?.balance.id

  useEffect(() => {
    if (selectedId) heading.current?.focus()
    else if (returnTo.current) {
      document.getElementById(returnTo.current)?.focus()
      returnTo.current = null
    }
  }, [selectedId])

  async function run(action: () => Promise<void>) {
    if (busy) return
    setBusy(true)
    setError('')
    try { await action() }
    catch (failure) { setError(failure instanceof Error ? failure.message : 'The ledger check failed.') }
    finally { setBusy(false) }
  }

  function reconcile(next: number, only = discrepanciesOnly) {
    void run(async () => {
      setReport(await adminRequest(`ledger-reconciliation?offset=${next}&discrepanciesOnly=${only}`) as Report)
      setOffset(next)
      setDiscrepanciesOnly(only)
      setDetail(null)
    })
  }

  function showDetail(balance: Balance, next: number) {
    void run(async () => {
      setDetail(await adminRequest('ledger-reconciliation/' + balance.kind + '/' + balance.id + '?offset=' + next) as Detail)
      setEntryOffset(next)
    })
  }

  return <details className="wallet-card ledger-reconciliation" aria-busy={busy}>
    <summary>Ledger reconciliation</summary>
    <p>Compare saved balances with the sum of ledger credits and debits.</p>
    <button type="button" className="primary" disabled={busy} onClick={() => reconcile(0)}>
      {busy ? 'Checking ledger…' : 'Run ledger check'}
    </button>
    {error && <p className="field-error" role="alert">{error}</p>}
    {report && !detail && <>
      <dl className="reconciliation-metrics">
        <div><dt>Balances checked</dt><dd>{report.checked}</dd></div>
        <div><dt>Matching balances</dt><dd>{report.checked - report.discrepancies}</dd></div>
        <div><dt>Discrepancies</dt><dd>{report.discrepancies}</dd></div>
      </dl>
      <p className={report.discrepancies ? 'reconciliation-status reconciliation-mismatch' : 'reconciliation-status'} role="status">
        {report.discrepancies
          ? `${report.discrepancies} ${report.discrepancies === 1 ? 'discrepancy needs' : 'discrepancies need'} review.`
          : 'All stored balances match the ledger.'}
      </p>
      <div className="reconciliation-list-heading">
        <h3>Balances</h3>
        <button type="button" className="voucher-button reconciliation-button" aria-pressed={discrepanciesOnly}
          disabled={busy} onClick={() => reconcile(0, !discrepanciesOnly)}>Discrepancies only</button>
      </div>
      {report.balances.length === 0 ? <p>{discrepanciesOnly ? 'No discrepancies found.' : 'No balances on this page.'}</p>
        : <ul className="reconciliation-balances" aria-label="Checked balances">
          {report.balances.map(balance => {
            const id = 'inspect-' + balance.kind + '-' + balance.id
            return <li key={id}>
              <span className="reconciliation-identity"><strong>{balance.label}</strong><small>{labels[balance.kind]}</small></span>
              <strong className="reconciliation-stored">{showAmount(balance.stored)}</strong>
              <span className={balance.mismatch ? 'reconciliation-chip reconciliation-mismatch' : 'reconciliation-chip'}>
                {balance.mismatch ? (balance.accountId ? showAmount(balance.difference) + ' difference' : 'Missing ledger account') : 'Matches'}
              </span>
              <button id={id} type="button" className="voucher-button reconciliation-button" disabled={busy}
                onClick={() => showDetail(balance, 0)}>Inspect {balance.label}</button>
            </li>
          })}
        </ul>}
      {(offset > 0 || report.hasMore) && <div className="payment-actions">
        <button type="button" className="text-button" disabled={busy || offset === 0}
          onClick={() => reconcile(offset - pageSize)}>Previous balances</button>
        <button type="button" className="text-button" disabled={busy || !report.hasMore}
          onClick={() => reconcile(offset + pageSize)}>Next balances</button>
      </div>}
    </>}
    {detail && <section className="reconciliation-detail" aria-labelledby="reconciliation-detail-title">
      <div className="reconciliation-list-heading">
        <h3 ref={heading} tabIndex={-1} id="reconciliation-detail-title">{detail.balance.label} · {labels[detail.balance.kind]}</h3>
        <button type="button" className="voucher-button reconciliation-button" disabled={busy} onClick={() => {
          returnTo.current = 'inspect-' + detail.balance.kind + '-' + detail.balance.id
          setDetail(null)
        }}>Back to balances</button>
      </div>
      <p>Saved balance minus the ledger total equals the difference.</p>
      <dl className="reconciliation-flow" aria-label="Balance comparison">
        <div><dt>Saved balance</dt><dd>{showAmount(detail.balance.stored)}</dd></div>
        <span aria-hidden="true">−</span>
        <div><dt>Calculated from ledger</dt><dd>{showAmount(detail.balance.calculated)}</dd></div>
        <span aria-hidden="true">=</span>
        <div className={detail.balance.mismatch ? 'reconciliation-mismatch' : ''}>
          <dt>Difference</dt><dd>{showAmount(detail.balance.difference)}</dd>
        </div>
      </dl>
      <h3>Ledger entries</h3>
      {detail.entries.length === 0 ? <p>No ledger entries on this page.</p> :
        <ul aria-label="Ledger entries">{detail.entries.map(entry => <li key={entry.reference}>
          <div><strong>{entry.side === 'CREDIT' ? 'Credit' : 'Debit'}</strong>
            <time dateTime={entry.createdAt}>{dateTime.format(new Date(entry.createdAt))}</time>
            <code>{entry.reference}</code></div>
          <strong>{entry.side === 'CREDIT' ? '+' : '−'}{euros(entry.amount)}</strong>
        </li>)}</ul>}
      {(entryOffset > 0 || detail.hasMore) && <div className="payment-actions">
        <button type="button" className="text-button" disabled={busy || entryOffset === 0}
          onClick={() => showDetail(detail.balance, entryOffset - pageSize)}>Previous entries</button>
        <button type="button" className="text-button" disabled={busy || !detail.hasMore}
          onClick={() => showDetail(detail.balance, entryOffset + pageSize)}>Next entries</button>
      </div>}
    </section>}
  </details>
}

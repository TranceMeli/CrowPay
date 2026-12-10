import { useEffect, useId, useState, type FormEvent, type ReactNode } from 'react'

export type TransactionQuery = { kind: string; from: string; to: string; page: number }
type TransactionPage<Entry> = { entries: Entry[]; page: number; hasMore: boolean }
type Result<Entry> = { query: TransactionQuery; revision: number; data: TransactionPage<Entry> | string }

const initialQuery = { kind: '', from: '', to: '', page: 0 }

export default function TransactionHistory<Entry extends { kind: string; reference: string }>({
  revision = 0, load, kinds, label, renderEntry,
}: {
  revision?: number
  load: (query: TransactionQuery) => Promise<TransactionPage<Entry>>
  kinds: readonly (readonly [string, string])[]
  label: string
  renderEntry: (entry: Entry) => ReactNode
}) {
  const prefix = useId()
  const [query, setQuery] = useState<TransactionQuery>(initialQuery)
  const [result, setResult] = useState<Result<Entry> | null>(null)
  const [filterError, setFilterError] = useState('')
  const active = result?.query === query && result.revision === revision ? result.data : null

  useEffect(() => {
    let current = true
    load(query).then(data => {
      if (current) setResult({ query, revision, data })
    }).catch(error => {
      if (current) setResult({ query, revision, data: error instanceof Error ? error.message : 'The transaction list could not be loaded.' })
    })
    return () => { current = false }
  }, [load, query, revision])

  function applyFilters(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    const from = String(fields.get('from'))
    const to = String(fields.get('to'))
    if (from && to && from > to) {
      setFilterError('The start date must be on or before the end date.')
      return
    }
    setFilterError('')
    setQuery({ kind: String(fields.get('kind')), from, to, page: 0 })
  }

  return <div className="merchant-transactions">
    <form onSubmit={applyFilters}>
      <div className="merchant-transaction-filters">
        <div><label htmlFor={prefix + "-kind"}>Transaction type</label>
          <select id={prefix + "-kind"} name="kind" defaultValue="">
            <option value="">All transactions</option>
            {kinds.map(([id, name]) => <option key={id} value={id}>{name}</option>)}
          </select></div>
        <div><label htmlFor={prefix + "-from"}>From (UTC)</label>
          <input id={prefix + "-from"} name="from" type="date" min="0001-01-01" max="9999-12-31"
            aria-invalid={Boolean(filterError)} aria-describedby={filterError ? prefix + '-error' : undefined} /></div>
        <div><label htmlFor={prefix + "-to"}>To (UTC)</label>
          <input id={prefix + "-to"} name="to" type="date" min="0001-01-01" max="9999-12-31"
            aria-invalid={Boolean(filterError)} aria-describedby={filterError ? prefix + '-error' : undefined} /></div>
      </div>
      {filterError && <p id={prefix + "-error"} className="field-error" role="alert">{filterError}</p>}
      <div className="payment-actions">
        <button type="submit" className="primary">Apply filters</button>
        <button type="reset" className="text-button" onClick={() => {
          setFilterError('')
          setQuery({ ...initialQuery })
        }}>Clear filters</button>
      </div>
    </form>
    {active === null ? <p role="status" className="loading-card">Loading transactions…</p>
      : typeof active === 'string' ? <>
        <p role="alert" className="error-summary">{active}</p>
        <button type="button" className="voucher-button" onClick={() => setQuery({ ...query })}>Retry transactions</button>
      </> : <>
        {active.entries.length === 0 ? <p role="status">No transactions match these filters.</p>
          : <ul className="merchant-transaction-list" aria-label={label}>
            {active.entries.map(entry => <li key={entry.kind + entry.reference}>{renderEntry(entry)}</li>)}
          </ul>}
        {(active.page > 0 || active.hasMore) && <nav className="payment-actions" aria-label="Transaction pages">
          <button type="button" className="voucher-button" disabled={active.page === 0}
            onClick={() => setQuery({ ...query, page: active.page - 1 })}>Previous page</button>
          <span>Page {active.page + 1}</span>
          <button type="button" className="voucher-button" disabled={!active.hasMore}
            onClick={() => setQuery({ ...query, page: active.page + 1 })}>Next page</button>
        </nav>}
      </>}
  </div>
}

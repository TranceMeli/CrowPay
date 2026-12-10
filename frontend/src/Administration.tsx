import { useState, type FormEvent } from 'react'
import { adminRequest } from './services/session'
import LedgerReconciliation from './LedgerReconciliation'
import ManualCredit from './ManualCredit'

const sections = ['USERS', 'MERCHANTS', 'VOUCHERS', 'TRANSACTIONS', 'AUDIT'] as const
type Section = typeof sections[number]
type Row = Record<string, string | boolean | null>
type Limits = { single: number; daily: number; monthly: number }
type LimitKind = 'P2P' | 'MERCHANT'
type Issued = { id: string; code: string; amount: string }

export default function Administration() {
  const [section, setSection] = useState<Section>('USERS')
  const [rows, setRows] = useState<Row[] | null>(null)
  const [offset, setOffset] = useState(0)
  const [limits, setLimits] = useState<Record<LimitKind, Limits> | null>(null)
  const [issued, setIssued] = useState<Issued[]>([])
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')

  async function load(target: Section, start: number) {
    const records = await adminRequest(`overview/${target}?offset=${start}`) as Row[]
    setSection(target)
    setRows(records)
    setOffset(start)
  }

  async function run(action: () => Promise<void>) {
    setBusy(true)
    setError('')
    setMessage('')
    try { await action() }
    catch (failure) { setError(failure instanceof Error ? failure.message : 'Administration request failed.') }
    finally { setBusy(false) }
  }

  function changeBlock(row: Row) {
    void run(async () => {
      await adminRequest(`${section.toLowerCase()}/${row.id}/blocked`, 'PUT', { blocked: !row.blocked })
      await load(section, offset)
      setMessage(row.blocked ? 'Access restored.' : 'Access blocked.')
    })
  }

  function merchantDecision(id: string, action: 'approve' | 'reject') {
    void run(async () => {
      await adminRequest(`merchants/${id}/${action}`, 'POST')
      await load(section, offset)
      setMessage('Merchant decision saved.')
    })
  }

  function issue(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    const merchantId = String(fields.get('merchantId')).trim()
    void run(async () => {
      const result = await adminRequest('vouchers', 'POST', {
        amount: Number(fields.get('amount')), quantity: Number(fields.get('quantity')),
        validDays: Number(fields.get('validDays')), kind: merchantId ? 'MERCHANT' : 'TOP_UP',
        ...(merchantId && { merchantId }),
      }) as Issued[]
      setIssued(result)
      setMessage('Vouchers issued. Copy the codes now.')
      await load('VOUCHERS', 0)
    })
  }

  function saveLimits(event: FormEvent<HTMLFormElement>, kind: LimitKind) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    void run(async () => {
      await adminRequest(`payment-limits/${kind}`, 'PUT', Object.fromEntries(fields))
      setLimits(await adminRequest('payment-limits') as Record<LimitKind, Limits>)
      setMessage('Payment limits saved.')
    })
  }

  return <section className="transfer-history administration" aria-labelledby="administration">
    <h2 id="administration">Administration</h2>
    <label htmlFor="admin-section">Records</label>
    <select id="admin-section" disabled={busy} value={section} onChange={event => {
      const target = event.currentTarget.value as Section
      void run(() => load(target, 0))
    }}>
      {sections.map(value => <option key={value} value={value}>{value[0] + value.slice(1).toLowerCase()}</option>)}
    </select>
    <button type="button" className="voucher-button" disabled={busy}
      onClick={() => void run(() => load(section, offset))}>{rows ? 'Refresh records' : 'Load records'}</button>
    {rows && (rows.length === 0 ? <p>No records on this page.</p> : <ul>
      {rows.map((row, i) => <li key={String(row.id ?? i)}>
        <dl>{Object.entries(row).map(([field, value]) => value != null && <div key={field}>
          <dt>{field.replaceAll('_', ' ')}</dt><dd>{typeof value === 'boolean' ? value ? 'Yes' : 'No' : value}</dd>
        </div>)}</dl>
        {(section === 'USERS' || section === 'MERCHANTS') &&
          <button type="button" className="voucher-button" disabled={busy}
            onClick={() => changeBlock(row)}>{row.blocked ? 'Unblock' : 'Block'}</button>}
        {section === 'MERCHANTS' && row.status === 'PENDING' && <>
          <button type="button" className="voucher-button" disabled={busy}
            onClick={() => merchantDecision(String(row.id), 'approve')}>Approve</button>
          <button type="button" className="voucher-button" disabled={busy}
            onClick={() => merchantDecision(String(row.id), 'reject')}>Reject</button>
        </>}
        {section === 'VOUCHERS' && row.status === 'ACTIVE' &&
          <button type="button" className="voucher-button" disabled={busy} onClick={() => void run(async () => {
            await adminRequest(`vouchers/${row.id}/block`, 'POST')
            await load(section, offset)
            setMessage('Voucher blocked.')
          })}>Block voucher</button>}
      </li>)}
    </ul>)}
    {rows && offset > 0 && <button type="button" className="voucher-button" disabled={busy}
      onClick={() => void run(() => load(section, offset - 50))}>Previous page</button>}
    {rows?.length === 50 && <button type="button" className="voucher-button" disabled={busy}
      onClick={() => void run(() => load(section, offset + 50))}>Next page</button>}
    <details>
      <summary>Issue vouchers</summary>
      <form onSubmit={issue}>
        <label htmlFor="issue-denomination">Voucher amount (EUR)</label>
        <select id="issue-denomination" name="amount">{[10, 25, 50, 100].map(amount =>
          <option key={amount} value={amount}>{amount}</option>)}</select>
        <label htmlFor="issue-quantity">Quantity</label>
        <input id="issue-quantity" name="quantity" type="number" min="1" max="50" defaultValue="1" required />
        <label htmlFor="issue-validity">Valid for (days)</label>
        <input id="issue-validity" name="validDays" type="number" min="1" max="365" defaultValue="30" required />
        <label htmlFor="issue-merchant">Merchant ID (optional for a general top-up)</label>
        <input id="issue-merchant" name="merchantId" maxLength={36} />
        <button className="voucher-button" disabled={busy}>Issue vouchers</button>
      </form>
      {issued.length > 0 && <ul>{issued.map(item => <li key={item.id}>
        <span>{item.amount} EUR</span><code>{item.code}</code>
      </li>)}</ul>}
    </details>
    <details>
      <summary>Payment limits</summary>
      <button type="button" className="voucher-button" disabled={busy} onClick={() => void run(async () => {
        setLimits(await adminRequest('payment-limits') as Record<LimitKind, Limits>)
      })}>Load limits</button>
      {limits && (['P2P', 'MERCHANT'] as const).map(kind => <form key={kind + JSON.stringify(limits[kind])}
        onSubmit={event => saveLimits(event, kind)}>
        <h3>{kind === 'P2P' ? 'Peer transfers' : 'Merchant payments'}</h3>
        {([['single', 'Per payment'], ['daily', 'Rolling 24 hours'], ['monthly', 'Rolling 30 days']] as const)
          .map(([field, label]) => <div key={field}>
            <label htmlFor={kind + field}>{label} (EUR)</label>
            <input id={kind + field} name={field} type="number" min="0.01" step="0.01"
              defaultValue={limits[kind][field]} required />
          </div>)}
        <button className="voucher-button" disabled={busy}>Save {kind === 'P2P' ? 'transfer' : 'merchant'} limits</button>
      </form>)}
    </details>
    <ManualCredit />
    <LedgerReconciliation />
    {error && <p role="alert">{error}</p>}
    {message && <p role="status">{message}</p>}
  </section>
}

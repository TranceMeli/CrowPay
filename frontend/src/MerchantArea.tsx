import { useEffect, useState } from 'react'
import { Alert, Button, Card, ConfigProvider, Input, Tag } from 'antd'
import { Controller, useForm } from 'react-hook-form'
import { loadMerchantDashboard, registerMerchant, type MerchantDashboard } from './services/session'
import { euros } from './paymentDisplay'
import MerchantPayout from './MerchantPayout'
import MerchantTransactions from './MerchantTransactions'

type RequestAccess = Pick<MerchantDashboard, 'merchant' | 'canRequestPayment' | 'sentRequests'>
type ApplicationForm = { name: string }

const theme = { token: { colorPrimary: '#184a3f', colorText: '#142f2b',
  fontFamily: "'Segoe UI', sans-serif", borderRadius: 8, borderRadiusLG: 16, controlHeight: 44 } }
const statuses = {
  PENDING: { label: 'Pending review', color: 'gold' },
  APPROVED: { label: 'Approved', color: 'green' },
  REJECTED: { label: 'Rejected', color: 'red' },
}

export default function MerchantArea({ role, onMembershipLoaded }: {
  role: 'USER' | 'ADMIN'
  onMembershipLoaded: (data: RequestAccess) => void
}) {
  const [dashboard, setDashboard] = useState<MerchantDashboard | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [historyOpen, setHistoryOpen] = useState(false)
  const [historyRevision, setHistoryRevision] = useState(0)
  const { control, handleSubmit, formState: { isSubmitting } } = useForm<ApplicationForm>({
    defaultValues: { name: '' },
  })

  useEffect(() => {
    let active = true
    loadMerchantDashboard().then(data => {
      if (!active) return
      setDashboard(data)
      onMembershipLoaded(data)
    }).catch(failure => {
      if (active) setError(failure instanceof Error ? failure.message : 'Merchant information is unavailable.')
    }).finally(() => { if (active) setLoading(false) })
    return () => { active = false }
  }, [onMembershipLoaded])

  async function refresh() {
    setLoading(true)
    setError('')
    try {
      const data = await loadMerchantDashboard()
      setDashboard(data)
      onMembershipLoaded(data)
      setHistoryRevision(current => current + 1)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Merchant information is unavailable.')
    } finally { setLoading(false) }
  }

  async function apply({ name }: ApplicationForm) {
    setError('')
    try {
      const merchant = await registerMerchant(name.trim())
      const data: MerchantDashboard = { merchant, overview: null, canRequestPayment: false, sentRequests: [] }
      setDashboard(data)
      onMembershipLoaded(data)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'The merchant application could not be submitted.')
    }
  }

  const merchant = dashboard?.merchant
  const overview = dashboard?.overview
  const status = merchant && statuses[merchant.status]

  return <ConfigProvider theme={theme}>
    <section aria-labelledby="merchant-heading">
      <h1 id="merchant-heading">Merchant area</h1>
      <div className="merchant-area">
        {error && <Alert type="error" showIcon title={error} />}
        {loading && !dashboard && <div className="wallet-card loading-card" role="status">Loading merchant information…</div>}
        {merchant && status && <Card title={merchant.name}>
          <p>Application status <Tag color={status.color}>{status.label}</Tag></p>
          <p>Your role <strong>{merchant.role.toLowerCase()}</strong></p>
          {overview && <dl className="merchant-metrics">
            <div><dt>Company wallet balance</dt><dd>{euros(overview.balance)}</dd></div>
            <div><dt>All-time payment turnover</dt><dd>{euros(overview.turnover)}</dd></div>
          </dl>}
          {merchant.status === 'PENDING' && <p>A CrowPay administrator will review your application.</p>}
          {merchant.status === 'APPROVED' && !overview && <p>Company wallet figures are unavailable for this account.</p>}
        </Card>}
        {overview && <details className="wallet-card merchant-transaction-panel"
          onToggle={event => setHistoryOpen(event.currentTarget.open)}>
          <summary>Transaction history</summary>
          {historyOpen && <MerchantTransactions revision={historyRevision} />}
        </details>}
        {overview && merchant?.role === 'OWNER' && <MerchantPayout onPaid={refresh} />}
        {dashboard && !merchant && role === 'USER' && <Card title="Apply as a merchant">
          <form noValidate onSubmit={handleSubmit(apply)}>
            <label htmlFor="merchant-name">Company name</label>
            <Controller name="name" control={control} rules={{
              validate: value => {
                const name = value.trim()
                if (!name || name.length > 120) return 'Enter a company name of 1 to 120 characters.'
                return ![...name].some(character => character.charCodeAt(0) < 32 || character.charCodeAt(0) === 127)
                  || 'Remove control characters from the company name.'
              },
            }} render={({ field, fieldState: { error } }) => <>
              <Input {...field} id="merchant-name" maxLength={120} autoComplete="organization" required
                status={error && 'error'} aria-invalid={Boolean(error)}
                aria-describedby={error ? 'merchant-name-error' : undefined} />
              {error && <p className="field-error" id="merchant-name-error" role="alert">{error.message}</p>}
            </>} />
            <Button type="primary" htmlType="submit" loading={isSubmitting} disabled={loading}>
              Submit application
            </Button>
          </form>
        </Card>}
        {dashboard && !merchant && role === 'ADMIN' && <p>This account does not belong to a merchant.</p>}
        <Button onClick={() => void refresh()} loading={loading} disabled={isSubmitting}>Refresh merchant status</Button>
      </div>
    </section>
  </ConfigProvider>
}

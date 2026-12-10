import { useState, type FormEvent } from 'react'
import { accountSecurity, registerAccount } from './services/session'
import { PrivacyLink } from './Privacy'

export type AccessView = 'login' | 'register' | 'recover'

export function AccountAccess({ view, onBack, onDone }: {
  view: Exclude<AccessView, 'login'>; onBack: () => void; onDone: (notice: string) => void
}) {
  const [reset, setReset] = useState(false)
  const [notice, setNotice] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const register = view === 'register'

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    const value = (key: string) => String(fields.get(key) ?? '')
    setBusy(true)
    setError('')
    try {
      if (register) {
        await registerAccount({ username: value('username').trim(), email: value('email').trim(), password: value('password') })
        onDone('Account created. Sign in to open your wallet.')
      } else if (reset) {
        await accountSecurity('password-reset/confirm', { code: value('code').trim(), newPassword: value('password') })
        onDone('Password reset. Sign in with your new password.')
      } else {
        await accountSecurity('password-reset/request', { email: value('email').trim() })
        setNotice('If the address is eligible, a code is available in the local test mailbox.')
        setReset(true)
      }
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'The request could not be completed.')
    } finally { setBusy(false) }
  }

  return <form className="panel" onSubmit={submit}>
    <h1>{register ? 'Create account' : 'Reset password'}</h1>
    {!register && <p className="intro">Password recovery uses the local test mailbox.</p>}
    {notice && <p role="status">{notice}</p>}
    {register && <><label htmlFor="create-user">Username</label>
      <input id="create-user" name="username" autoComplete="username" pattern="[A-Za-z0-9._\-]{3,50}" required
        aria-describedby="create-user-hint" />
      <small id="create-user-hint">Use 3 to 50 letters, numbers, dots, underscores or hyphens.</small></>}
    {(register || !reset) && <><label htmlFor="create-email">Email address</label>
      <input id="create-email" name="email" type="email" autoComplete="email" maxLength={254} required /></>}
    {reset && <><label htmlFor="reset-code">Recovery code</label>
      <input id="reset-code" name="code" autoComplete="one-time-code" required /></>}
    {(register || reset) && <><label htmlFor="new-password">{register ? 'Password' : 'New password'}</label>
      <input id="new-password" name="password" type="password" autoComplete="new-password"
        minLength={15} maxLength={128} required aria-describedby="password-hint" />
      <small id="password-hint">Use at least 15 characters.</small></>}
    {register && <small><PrivacyLink /></small>}
    {error && <p role="alert">{error}</p>}
    <button className="primary" disabled={busy}>{register ? 'Create account' : reset ? 'Reset password' : 'Request recovery code'}</button>
    <button type="button" className="text-button" disabled={busy} onClick={onBack}>Back to sign in</button>
  </form>
}

export function AccountSecurity({ verified, onVerified, onPasswordChanged }: {
  verified: boolean; onVerified: () => void; onPasswordChanged: () => void
}) {
  const [mail, setMail] = useState<{ recipient: string; code: string } | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  async function run(action: () => Promise<void>) {
    setBusy(true)
    setError('')
    setNotice('')
    try { await action() }
    catch (failure) { setError(failure instanceof Error ? failure.message : 'The request could not be completed.') }
    finally { setBusy(false) }
  }
  return <section className="transfer-history" aria-labelledby="account-security">
    <h2 id="account-security">Account security</h2>
    {!verified && <details>
      <summary>Verify email address</summary>
      <p>Request a code through the local mail simulation.</p>
      <button type="button" className="voucher-button" disabled={busy}
        onClick={() => void run(async () => setMail(await accountSecurity('email-verification/request')))}>Request verification code</button>
      {mail && <p role="status">Simulated email for {mail.recipient} · Code <code>{mail.code}</code></p>}
      <form onSubmit={event => {
        event.preventDefault()
        const code = String(new FormData(event.currentTarget).get('code')).trim()
        void run(async () => {
          await accountSecurity('email-verification/confirm', { code })
          setMail(null)
          onVerified()
          setNotice('Email address verified.')
        })
      }}>
        <label htmlFor="verify-code">Verification code</label>
        <input id="verify-code" name="code" autoComplete="one-time-code" required />
        <button className="voucher-button" disabled={busy}>Verify email</button>
      </form>
    </details>}
    <details>
      <summary>Change password</summary>
      <p>Changing your password signs you out on all devices.</p>
      <form onSubmit={event => {
        event.preventDefault()
        const fields = new FormData(event.currentTarget)
        const currentPassword = String(fields.get('current'))
        const newPassword = String(fields.get('replacement'))
        void run(async () => {
          if (currentPassword === newPassword) throw new Error('Choose a different new password.')
          await accountSecurity('password', { currentPassword, newPassword })
          onPasswordChanged()
        })
      }}>
        <label htmlFor="change-current">Current password</label>
        <input id="change-current" name="current" type="password" autoComplete="current-password" maxLength={128} required />
        <label htmlFor="change-new">New password</label>
        <input id="change-new" name="replacement" type="password" autoComplete="new-password" minLength={15} maxLength={128} required />
        <button className="voucher-button" disabled={busy}>Change password</button>
      </form>
    </details>
    {error && <p role="alert">{error}</p>}
    {notice && <p role="status">{notice}</p>}
  </section>
}

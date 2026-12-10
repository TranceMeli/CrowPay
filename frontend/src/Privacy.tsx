import type { Profile } from './services/session'

export function PrivacyLink() {
  return <a href={import.meta.env.BASE_URL + 'privacy.html'} target="_blank" rel="noopener noreferrer">
    Privacy and cookies (opens in a new tab)
  </a>
}

export function AccountPrivacy({ profile }: { profile: Profile }) {
  function downloadProfile() {
    const { username, email, payflowId, role, emailVerified } = profile
    const data = JSON.stringify({ username, email, crowPayId: payflowId, role, emailVerified }, null, 2)
    const url = URL.createObjectURL(new Blob([data + '\n'], { type: 'application/json' }))
    const link = document.createElement('a')
    link.href = url
    link.download = 'crowpay-profile.json'
    link.click()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  }

  return <section className="transfer-history" aria-labelledby="account-privacy">
    <h2 id="account-privacy">Privacy</h2>
    <p>Download your username, email address, CrowPay ID, role, and email verification status.</p>
    <button type="button" className="voucher-button" onClick={downloadProfile}>Download profile (JSON)</button>
  </section>
}

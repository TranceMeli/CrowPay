const projectUrl = 'https://github.com/TranceMeli/CrowPay'
const publicPath = import.meta.env.BASE_URL

export default function AppFooter() {
  return <footer className="app-footer">
    <div className="footer-identity">
      <strong>CrowPay</strong>
      <p>Simulated EUR payments</p>
      <small>© 2026 Melanie S.</small>
    </div>
    <nav className="footer-nav" aria-label="Footer navigation">
      <div>
        <h2>Privacy &amp; legal</h2>
        <ul>
          <li><a href={publicPath + 'privacy.html'}>Privacy notice</a></li>
          <li><a href={publicPath + 'privacy.html#cookies'}>Cookie settings</a></li>
          <li><a href={publicPath + 'project-info.html'}>Legal notice</a></li>
          <li><a href={publicPath + 'project-info.html#demo-use'}>Demo use</a></li>
        </ul>
      </div>
      <div>
        <h2>Resources</h2>
        <ul>
          <li><a href={projectUrl + '/blob/main/docs/crowpay.md'}>Documentation</a></li>
          <li><a href={projectUrl + '/issues'}>Project support</a></li>
        </ul>
      </div>
    </nav>
  </footer>
}

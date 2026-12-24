import { readFileSync, writeFileSync, appendFileSync, existsSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { summarizeCoverage, coverageSummary, minimumLineCoverage } from './coverage.mjs'

const env = process.env
const root = new URL('../', import.meta.url)
const file = path => new URL(path, root)
const repo = 'https://github.com/TranceMeli/CrowPay'
const read = path => existsSync(file(path)) ? JSON.parse(readFileSync(file(path), 'utf8')) : {}

// Match named scenarios so duplicate results cannot conceal a missing financial control.
export const scenarios = {
  competingTransfersCannotOverdraw: ['Overdraft protection', 'Only one €80 transfer from €100 succeeds.'],
  doubleClickBooksOnce: ['Duplicate submission', 'Two simultaneous submissions return the same receipt.'],
  lostResponseReplaysOriginalPosting: ['Retry after lost reply', 'Same key returns one posting. A changed amount is rejected.'],
  failureAfterPostingRollsBackEverything: ['Rollback', 'A failed transaction leaves no debit, credit or receipt.'],
  hundredConcurrentAttemptsConserveFunds: ['100 simultaneous attempts', 'Exactly 50 of 100 one-euro transfers from €50 succeed.'],
  concurrentVoucherRedemptionCreditsOnce: ['Voucher redemption', 'Two redemptions produce a single €25 credit.'],
  paymentAndCancellationAreExclusive: ['Payment or cancellation', 'Only one decision commits. Balances match the outcome.'],
  outsiderCannotPayAnotherCustomersRequest: ['Payment authorization', 'A different customer cannot pay the request.'],
  restrictedCreditCannotFundAnotherShop: ['Merchant credit', 'Restricted credit cannot fund a different merchant.'],
  reconciliationDetectsAndIsolatesDrift: ['Ledger reconciliation', 'A €1 discrepancy is detected and rolled back.'],
}

export function loadResults(raw) {
  const stages = []
  for (const clients of [1,5,10]) {
    const stage = Array.isArray(raw?.stages) && raw.stages.find(s => s?.clients === clients)
    if (!stage) continue
    const fields = ['requests','iterations','rps','errorRate','checks','failures','median','p95','p99','transferP95']
    if (!fields.every(key => Number.isFinite(stage[key]) && stage[key] >= 0)) continue
    const passed = stage.requests === clients * 40 && stage.iterations === clients * 10 &&
      stage.checks === stage.requests && stage.failures === 0 && stage.errorRate === 0 &&
      stage.rps > 0 && stage.median <= stage.p95 && stage.p95 <= stage.p99 &&
      stage.p95 < 500 && stage.p99 < 1000 && stage.transferP95 < 500
    stages.push({ clients, passed, ...Object.fromEntries(fields.map(key => [key,stage[key]])) })
  }
  const balanced = raw?.balanced === true
  const complete = stages.length === 3 && raw.stages.length === 3
  const status = !complete ? 'Missing' : balanced && stages.every(s => s.passed) ? 'Passed' : 'Failed'
  return { stages, balanced, status }
}

export function evaluate(rows, checks, vitals, mode, rawLoad, lines) {
  const local = mode === 'local'
  const gates = []
  // Compare exact counts. A percentage rounded to 80.0 may still be below the floor.
  const valid = Number.isSafeInteger(lines?.total) && lines.total > 0 &&
    Number.isSafeInteger(lines.covered) && lines.covered >= 0 && lines.covered <= lines.total
  gates.push({ label:'Backend coverage', rule:'At least ' + minimumLineCoverage + '% of Java lines',
    result: valid ? lines.covered + '/' + lines.total : 'No valid report',
    status: !valid ? 'Missing' : lines.covered * 100 >= lines.total * minimumLineCoverage ? 'Passed' : 'Failed' })
  const load = loadResults(rawLoad)
  gates.push({ label:'k6 load', rule:'3 stages · zero errors · latency budgets · ledger match',
    status:load.status, result:load.stages.filter(s => s.passed).length + '/3 stages' })
  const financial = rows.filter(r => r.group === 'Financial Integrity')
  const integrity = Object.entries(scenarios).map(([name,[label,rule]]) => {
    const matches = financial.filter(r => r.name === name)
    const status = !matches.length ? 'Missing' : matches.length > 1 ? 'Duplicate' : matches[0].status
    return { label, rule, status }
  })
  const verified = integrity.filter(s => s.status === 'Passed').length
  gates.push({ label:'Financial Integrity', rule:'Every required scenario passes once',
    status: verified === integrity.length && financial.every(r => r.status === 'Passed') ? 'Passed' : 'Failed',
    result: verified + '/' + integrity.length })
  for (const [id, label, rule] of [
    ['lint','Static checks','Lint and types'],
    ['secrets','Secrets','No matching credentials'],
    ['build','Build','Production bundle'],
    ['security','Dependencies','No high or critical npm findings'],
  ]) {
    const status = checks[id] === 'success' ? 'Passed' : checks[id] === 'failure' ? 'Failed' : 'Missing'
    gates.push({ label, rule, status })
  }
  for (const [label, minimum, rule] of [
    ['Unit',6,'Payment calculations'],
    ['Backend',58,'API, banking, vouchers, permissions and ledger'],
    ['Browser',2,'Registration, recovery and payment'],
    ['Acceptance',1,'Customer, merchant and admin'],
    ['Compatibility',local ? 1 : 3,'Keyboard and layout'],
    ['Accessibility',local ? 1 : 3,'No critical axe findings'],
    ['Performance',local ? 1 : 3,'LCP < 2.5 s and CLS < 0.1'],
  ]) {
    const cases = rows.filter(r => r.group === label || (r.group === 'Quality' && r.name.includes(label)))
    const passed = cases.filter(r => r.status === 'Passed').length
    let status = cases.length < minimum ? 'Missing' : 'Passed'
    if (cases.some(r => ['Failed','Skipped'].includes(r.status))) status = 'Failed'
    else if (status === 'Passed' && cases.some(r => r.status === 'Flaky')) status = 'Flaky'
    let result = passed + '/' + cases.length
    if (label === 'Performance') {
      if (!(vitals.lcp > 0 && vitals.lcp < 2500 && vitals.cls >= 0 && vitals.cls < 0.1)) status = 'Failed'
      if (Number.isFinite(vitals.lcp) && Number.isFinite(vitals.cls)) result = Math.round(vitals.lcp) + ' ms · ' + vitals.cls.toFixed(3)
    }
    gates.push({ label, rule, status, result })
  }
  const count = status => rows.filter(r => r.status === status).length
  const blocked = mode === 'failure' || count('Failed') || count('Skipped') ||
    gates.some(g => g.status === 'Failed' || (!local && g.status === 'Missing'))
  const state = blocked ? 'Blocked' : local || count('Flaky') || checks.retry ? 'Review' : 'Ready'
  return { state, gates, integrity, load, total: rows.length, passed: count('Passed'), failed: count('Failed'),
    skipped: count('Skipped'), flaky: count('Flaky'), seconds: Math.round(rows.reduce((n,r) => n + r.time, 0)) }
}

async function generate() {
  const { rows, coverage } = JSON.parse(readFileSync(0,'utf8'))
  const mode = env.CROWPAY_REPORT_MODE
  const checks = JSON.parse(env.CROWPAY_CHECKS || '{}')
  const summary = summarizeCoverage(coverage)
  const report = evaluate(rows, checks, read('frontend/playwright-report/vitals.json'), mode,
    read('frontend/playwright-report/load/results.json'), summary?.metrics[0])
  report.coverage = summary
  report.history = []
  if (mode !== 'local') {
    const run = env.GITHUB_RUN_ID
    const sha = env.GITHUB_SHA
    const branch = (env.GITHUB_HEAD_REF || env.GITHUB_REF_NAME || 'main').replace(/[^a-zA-Z0-9._/-]/g,'-')
    const attempt = Number(env.GITHUB_RUN_ATTEMPT || 1)
    Object.assign(report, { run, sha, branch, attempt, number: Number(env.GITHUB_RUN_NUMBER || run),
      timestamp: new Date().toISOString(), retry: !!checks.retry })
    if (env.CROWPAY_HISTORY === 'true') {
      try {
        const response = await fetch('https://trancemeli.github.io/CrowPay/history.json', { signal: AbortSignal.timeout(6000) })
        if (response.ok) {
          const previous = await response.json()
          for (const row of previous.slice(-19)) {
            const { id, number, attempt, total, passed, flaky } = row
            if (/^\d+$/.test(String(id)) && [number,attempt,total,passed,flaky].every(n => Number.isSafeInteger(n) && n >= 0)
                && passed + flaky <= total && !(id === run && attempt === report.attempt)) {
              const lines = Number.isFinite(row.lines) && row.lines >= 0 && row.lines <= 100 ? row.lines : null
              report.history.push({ id: String(id), number, attempt, total, passed, flaky, lines })
            }
          }
        }
      } catch { console.error('Previous Pages history unavailable.') }
    }
    report.history.push({ id: run, number: report.number, attempt, total: report.total, passed: report.passed,
      flaky: report.flaky, lines: report.coverage?.metrics[0].value ?? null })
    writeFileSync(file('_site/history.json'), JSON.stringify(report.history))
    if (env.GITHUB_STEP_SUMMARY) {
      const summary = [
        '## CrowPay · ' + report.state,
        '[Run #' + report.number + '](' + repo + '/actions/runs/' + run + ') · ' + branch + ' · ' + sha.slice(0,7) + ' · CI · Attempt ' + attempt,
        '', report.total + ' tests · ' + report.passed + ' passed · ' + report.failed + ' failed · ' + report.skipped + ' skipped · ' + report.flaky + ' flaky · ' + report.seconds + ' s test time',
        '', '| Gate | Requirement | Result | Status |','|---|---|---|---|',
        ...report.gates.map(g => '| '+[g.label,g.rule,g.result || '—',g.status].join(' | ')+' |'),
        ...coverageSummary(report.coverage),
        '', '### k6 payment load', '',
        '| Clients | Requests | Req/s | Median | p95 | p99 | Transfer p95 | HTTP errors | Failed checks |',
        '|---|---|---|---|---|---|---|---|---|',
        ...report.load.stages.map(s => '| ' + [s.clients,s.requests,s.rps.toFixed(1),
          ...[s.median,s.p95,s.p99,s.transferP95].map(v => v.toFixed(1) + ' ms'),
          (100*s.errorRate).toFixed(2) + '%',s.failures].join(' | ') + ' |'),
        '', 'Post-load verification: ' + (report.load.balanced ? '160 transfers reconciled' : 'Unverified'),
        '', '### Financial Integrity', '',
        ...report.integrity.map(s => '- **' + s.status + '** · ' + s.label + ' — ' + s.rule),
        '', '[Main dashboard](https://trancemeli.github.io/CrowPay/) · [Test guide](' + repo + '/blob/' + sha + '/test.md)', ''
      ]
      appendFileSync(env.GITHUB_STEP_SUMMARY, summary.join('\n'))
    }
    if (env.GITHUB_OUTPUT) appendFileSync(env.GITHUB_OUTPUT, 'decision=' + report.state + '\n')
  }
  console.log(JSON.stringify(report))
}
if (process.argv[1] === fileURLToPath(import.meta.url)) await generate()

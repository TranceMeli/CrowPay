import http from 'k6/http'
import { check, sleep } from 'k6'
import { Trend } from 'k6/metrics'

const clients = Number(__ENV.CROWPAY_CLIENTS)
const port = __ENV.CROWPAY_API_PORT
if (![1, 5, 10].includes(clients) || !/^\d{1,5}$/.test(port) ||
    !/^crowpay_e2e_[0-9a-f]{32}$/.test(__ENV.CROWPAY_E2E_DB)) {
  throw new Error('Use scripts/test-e2e.ps1 -LoadTest with a disposable database.')
}
const api = 'http://127.0.0.1:' + port + '/api/v1'
const headers = { Authorization: 'Bearer ' + __ENV.CROWPAY_LOAD_TOKEN }
const transfer = new Trend('transfer_duration', true)
export const options = {
  scenarios: { payments: { executor: 'per-vu-iterations', vus: clients, iterations: 10, maxDuration: '60s', gracefulStop: '0s' } },
  maxRedirects: 0,
  summaryTrendStats: ['med', 'p(95)', 'p(99)'],
  thresholds: {
    checks: ['rate==1'],
    http_req_failed: ['rate==0'],
    http_req_duration: ['p(95)<500', 'p(99)<1000'],
    transfer_duration: ['p(95)<500'],
    iterations: ['count==' + clients * 10],
    http_reqs: ['count==' + clients * 40],
  },
}

function json(response) {
  try { return response.json() } catch { return null }
}

export default function () {
  const params = { headers, timeout: '5s' }
  const wallet = http.get(api + '/wallet', params)
  check(wallet, { 'EUR wallet available': r => r.status === 200 && json(r)?.currency === 'EUR' && Number(json(r)?.balance) >= 0 })
  const key = '00000000-0000-4000-8000-' + String(clients * 10000 + __VU * 100 + __ITER).padStart(12, '0')
  const body = JSON.stringify({ recipientId: __ENV.CROWPAY_RECIPIENT, amount: '0.01' })
  const send = () => http.post(api + '/payments/p2p', body, {
    headers: { ...headers, 'Content-Type': 'application/json', 'Idempotency-Key': key }, timeout: '5s',
  })
  const payment = send()
  transfer.add(payment.timings.duration)
  const receipt = json(payment)
  check(payment, { 'one-cent transfer booked': r => r.status === 200 && !!receipt?.postingId &&
    receipt.amount === '0.01' && receipt.recipientId === __ENV.CROWPAY_RECIPIENT })
  check(send(), { 'same receipt on retry': r => r.status === 200 && !!receipt?.postingId && json(r)?.postingId === receipt.postingId })
  const history = http.get(api + '/payments/p2p', params)
  check(history, { 'outgoing transfer history': r => r.status === 200 && json(r)?.[0]?.direction === 'OUTGOING' })
  sleep(0.35)
}

// Export only aggregate numbers. Requests and sessions remain in the test process.
export function handleSummary(data) {
  const values = name => data.metrics[name]?.values || {}
  const duration = values('http_req_duration')
  const result = {
    clients, requests: values('http_reqs').count, iterations: values('iterations').count,
    rps: values('http_reqs').rate, errorRate: values('http_req_failed').rate,
    checks: values('checks').passes, failures: values('checks').fails,
    median: duration.med, p95: duration['p(95)'], p99: duration['p(99)'],
    transferP95: values('transfer_duration')['p(95)'],
  }
  return { ['stage-' + clients + '.json']: JSON.stringify(result), stdout: JSON.stringify(result) + '\n' }
}

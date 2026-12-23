import test from 'node:test'
import assert from 'node:assert/strict'
import { evaluate } from './quality-gates.mjs'

const checks = { lint:'success', secrets:'success', build:'success', security:'success' }
const vitals = { lcp:500, cls:0 }
function data() {
  return Object.entries({ Unit:6, Backend:30, Browser:2, Acceptance:1, Compatibility:3, Accessibility:3, Performance:3 })
    .flatMap(([group, n]) => Array.from({length:n}, () => ({group,status:'Passed',time:1})))
}
test('complete green run is ready', () => {
  assert.equal(evaluate(data(),checks,vitals,'success').state,'Ready')
})
test('missing checks, a missing case or exceeded budgets block the run', () => {
  assert.equal(evaluate(data(),{},vitals,'success').state,'Blocked')
  assert.equal(evaluate(data().slice(1),checks,vitals,'success').state,'Blocked')
  assert.equal(evaluate(data(),checks,{lcp:2500,cls:0},'success').state,'Blocked')
  assert.equal(evaluate(data(),checks,{lcp:200,cls:0.1},'success').state,'Blocked')
})
test('failed or skipped cases block while recovered browser tests require review', () => {
  const cases = data()
  for (const status of ['Failed','Skipped','Flaky']) {
    cases.find(c => c.group === 'Browser').status = status
    assert.equal(evaluate(cases,checks,vitals,'success').state,status === 'Flaky' ? 'Review' : 'Blocked')
  }
})

import test from 'node:test'
import assert from 'node:assert/strict'
import { evaluate, scenarios } from './quality-gates.mjs'

const checks = { lint:'success', secrets:'success', build:'success', security:'success' }
const vitals = { lcp:500, cls:0 }
function data() {
  return Object.entries({ Unit:6, Backend:30, Browser:2, Acceptance:1, Compatibility:3, Accessibility:3, Performance:3 })
    .flatMap(([group, n]) => Array.from({length:n}, () => ({group,status:'Passed',time:1})))
    .concat(Object.keys(scenarios).map(name => ({group:'Financial Integrity',name,status:'Passed',time:1})))
}
test('complete green run is ready', () => {
  assert.equal(evaluate(data(),checks,vitals,'success').state,'Ready')
})
test('every financial scenario must pass exactly once, even when CI reports success', () => {
  assert.equal(Object.keys(scenarios).length,10)
  for (const name of Object.keys(scenarios)) {
    const rows = data()
    const target = rows.find(row => row.name === name)
    const missing = rows.filter(row => row !== target)
    for (const bad of [missing, [...rows,target], ...['Skipped','Flaky','Failed'].map(status => [...missing,{...target,status}])]) {
      const report = evaluate(bad,checks,vitals,'success')
      assert.equal(report.state,'Blocked')
      assert.equal(report.gates.find(g => g.label === 'Financial Integrity').status,'Failed')
    }
  }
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

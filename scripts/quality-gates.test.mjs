import test from 'node:test'
import assert from 'node:assert/strict'
import { evaluate as decide, scenarios } from './quality-gates.mjs'
import { summarizeCoverage, coverageSummary } from './coverage.mjs'

test('JaCoCo weights subpackages by executable lines and keeps missing results distinct from zero', () => {
  const raw = {
    counters:{ LINE:{covered:1,total:10}, METHOD:{covered:0,total:2} },
    packages:[
      {name:'com/example/backend/auth/controller',counters:{LINE:{covered:1,total:1}},gaps:[]},
      {name:'com/example/backend/auth/service',counters:{LINE:{covered:0,total:9}},
        gaps:[{name:'Service',missed:9,total:9}]},
    ]
  }
  const coverage = summarizeCoverage(raw)
  assert.equal(coverage.groups[1].value,10)
  assert.equal(coverage.metrics[1].value,null)
  assert.equal(coverage.metrics[2].value,0)
  assert.equal(coverage.gaps[0].name,'Service')
  assert.match(coverageSummary(coverage).join('\n'),/Authentication \| 1\/10 \| 10%/)
  assert.equal(summarizeCoverage(null),null)
  raw.counters.LINE.total++
  assert.throws(() => summarizeCoverage(raw), /disagree/)
})

function sampleLoad() {
  return { balanced:true, stages:[1,5,10].map(clients => ({
    clients, requests:clients*40, iterations:clients*10, rps:10, checks:clients*40,
    failures:0, errorRate:0, median:15, p95:100, p99:700, transferP95:150,
  })) }
}
const passingLines = { covered: 80, total: 100 }
const evaluate = (...args) => decide(...args,sampleLoad(),passingLines)

const checks = { lint:'success', secrets:'success', build:'success', security:'success' }
const vitals = { lcp:500, cls:0 }
function data() {
  return Object.entries({ Unit:6, Backend:58, Browser:2, Acceptance:1, Compatibility:3, Accessibility:3, Performance:3 })
    .flatMap(([group, n]) => Array.from({length:n}, () => ({group,status:'Passed',time:1})))
    .concat(Object.keys(scenarios).map(name => ({group:'Financial Integrity',name,status:'Passed',time:1})))
}
test('complete green run is ready', () => {
  assert.equal(evaluate(data(),checks,vitals,'success').state,'Ready')
})
test('backend line gate requires valid counters and uses the exact 80% boundary', () => {
  const run = lines => decide(data(),checks,vitals,'success',sampleLoad(),lines)
  assert.equal(run({covered:4,total:5}).state,'Ready')
  assert.equal(run({covered:81,total:100}).state,'Ready')
  for (const lines of [null, {covered:0,total:0}, {covered:101,total:100}, {covered:7999,total:10000}]) {
    assert.equal(run(lines).state,'Blocked')
  }
})
test('k6 requires all stages, reconciled balances and valid results below every limit', () => {
  const run = load => decide(data(),checks,vitals,'success',load,passingLines)
  const load = sampleLoad()
  assert.equal(run(load).state,'Ready')
  assert.equal(run(undefined).state,'Blocked')
  assert.equal(run({...load,balanced:false}).state,'Blocked')
  assert.equal(run({...load,stages:load.stages.slice(1)}).state,'Blocked')
  for (const change of [{clients:5},{requests:399},{iterations:99},{rps:0},{errorRate:0.01},
    {checks:399},{failures:1},{p95:500},{p99:1000},{transferP95:500},{median:null}]) {
    const invalid = sampleLoad()
    Object.assign(invalid.stages[2],change)
    assert.equal(run(invalid).state,'Blocked',JSON.stringify(change))
  }
  load.stages[0].token = 'private'
  assert.ok(!JSON.stringify(run(load)).includes('private'))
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
  const incomplete = data()
  incomplete.splice(incomplete.findIndex(row => row.group === 'Backend'),1)
  assert.equal(evaluate(incomplete,checks,vitals,'success').state,'Blocked')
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

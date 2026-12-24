export const minimumLineCoverage = 80
const areas = {
  payment: ['Payments',95], ledger: ['Ledger',95], auth: ['Authentication',90],
  voucher: ['Vouchers',90], administration: ['Administration',80],
  merchant: ['Merchants'], wallet: ['Wallet'], user: ['Users'],
  common: ['Common'], config: ['Configuration'], root: ['Application'],
}

export function percent(counter) {
  return counter?.total ? Math.round(counter.covered * 1000 / counter.total) / 10 : null
}

export function summarizeCoverage(raw) {
  if (!raw?.counters?.LINE?.total || !raw.packages?.length) return null
  const packages = new Map()
  const gaps = []
  for (const pkg of raw.packages) {
    const key = pkg.name.split('/')[3] || 'root'
    const [label,target] = areas[key] || [key]
    if (!packages.has(key)) packages.set(key,{ label, target, covered:0, total:0 })
    const group = packages.get(key)
    group.covered += pkg.counters.LINE?.covered || 0
    group.total += pkg.counters.LINE?.total || 0
    for (const gap of pkg.gaps) {
      gaps.push({ area:label, name:gap.name, missed:gap.missed, total:gap.total })
    }
  }
  const lines = [...packages.values()].filter(g => g.total)
  const totals = raw.counters.LINE
  for (const property of ['covered','total']) {
    if (lines.reduce((sum,g) => sum + g[property],0) !== totals[property]) {
      throw new Error('JaCoCo package counts disagree with the backend total')
    }
  }
  const metrics = ['LINE','BRANCH','METHOD','CLASS'].map((type,i) => ({
    label:['Lines','Branches','Methods','Classes'][i], ...raw.counters[type], value:percent(raw.counters[type])
  }))
  const groups = [{label:'Backend',target:minimumLineCoverage,...totals},...lines.sort((a,b) => a.covered/a.total - b.covered/b.total)]
  return { metrics, groups:groups.map(g => ({...g,value:percent(g)})),
    gaps:gaps.sort((a,b) => b.missed - a.missed).slice(0,10) }
}

export function coverageSummary(coverage) {
  if (!coverage) return ['', '### JaCoCo coverage unavailable', '']
  return ['', '### JaCoCo · Maven backend tests', '',
    ...coverage.metrics.map(m => '- ' + m.label + ': ' + (m.value === null ? 'N/A' : m.value + '% (' + m.covered + '/' + m.total + ')')),
    '', '| Area | Lines covered | Coverage | Target |','|---|---|---|---|',
    ...coverage.groups.map(g => '| ' + [g.label,g.covered + '/' + g.total,g.value + '%',
      g.target ? g.target + (g.label === 'Backend' ? '% required' : '% advisory') : '—'].join(' | ') + ' |'),
    '', 'Download the jacoco-backend artifact for the annotated source report.', '']
}

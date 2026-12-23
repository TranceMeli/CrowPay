import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'

// Print paths only. Never copy matching credentials into the Actions log.
const patterns = [
  /-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----/,
  /\b(?:gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{80,}|AKIA[A-Z0-9]{16}|sk_live_[A-Za-z0-9]{20,})\b/,
]
const paths = execFileSync('git',['ls-files','-z'],{encoding:'utf8'}).split('\0').filter(Boolean)
for (const path of paths) {
  const source = readFileSync(path,'utf8')
  if (patterns.some(pattern => pattern.test(source)) || /(^|\/)\.env(\.(local|production|development))?$/.test(path)) {
    console.error('Potential credential in ' + path)
    process.exitCode = 1
  }
}

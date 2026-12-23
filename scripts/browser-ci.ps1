param([switch]$MvpAcceptance)
$ErrorActionPreference = 'Stop'
$name = if ($MvpAcceptance) { 'acceptance' } else { 'regression' }
$report = Join-Path $PSScriptRoot "../frontend/playwright-report/$name.xml"
try {
    & "$PSScriptRoot/test-e2e.ps1" -MvpAcceptance:$MvpAcceptance
} catch {
    if (!(Test-Path $report)) { throw }
    Copy-Item $report "$report.first"
    Write-Warning "Retrying $name once with a fresh database."
    Add-Content $env:GITHUB_ENV 'CROWPAY_RETRY=true'
    & "$PSScriptRoot/test-e2e.ps1" -MvpAcceptance:$MvpAcceptance
}

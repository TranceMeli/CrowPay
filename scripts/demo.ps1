param([switch]$Reset)

$ErrorActionPreference = 'Stop'
if (-not $env:DB_PASSWORD) { throw 'Set DB_PASSWORD before preparing the demo database.' }

$pgBin = if ($env:CROWPAY_PG_BIN) { $env:CROWPAY_PG_BIN } else { 'C:/Program Files/PostgreSQL/19/bin' }
$previousPassword = $env:PGPASSWORD
try {
    $env:PGPASSWORD = $env:DB_PASSWORD
    $resetValue = if ($Reset) { 'true' } else { 'false' }
    & (Join-Path $pgBin 'psql.exe') -X -w -h localhost -U postgres -d postgres `
        -v "reset=$resetValue" -f (Join-Path $PSScriptRoot 'demo-database.sql')
    if ($LASTEXITCODE) { throw 'Could not prepare the demo database. Stop the demo backend before a reset.' }
} finally {
    $env:PGPASSWORD = $previousPassword
}
Write-Host 'Start the backend with the demo profile to initialize the demo data.'

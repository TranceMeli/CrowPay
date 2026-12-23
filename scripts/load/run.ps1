$ErrorActionPreference = 'Stop'
if ($env:CROWPAY_E2E_DB -notmatch '^crowpay_e2e_[0-9a-f]{32}$' -or $env:CROWPAY_API_PORT -notmatch '^\d{1,5}$') {
    throw 'Start load tests through scripts/test-e2e.ps1 -LoadTest.'
}
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$reports = Join-Path $root 'frontend/playwright-report/load'
New-Item -ItemType Directory -Force -Path $reports | Out-Null
$pg = @('-X', '-v', 'ON_ERROR_STOP=1', '-h', 'localhost', '-U', 'postgres', '-d', $env:CROWPAY_E2E_DB)
& $env:CROWPAY_E2E_PSQL @pg -f (Join-Path $root 'backend/backend/src/main/resources/db/demo/V999999__seed_isolated_demo.sql')
if ($LASTEXITCODE) { throw 'Could not seed the load database.' }

# Verify the official binary before running it. No global installation is needed.
$windowsHost = $env:OS -eq 'Windows_NT'
$platform = if ($windowsHost) { 'windows-amd64' } else { 'linux-amd64' }
$bundle = "k6-v1.6.1-$platform"
$archive = if ($windowsHost) { "$bundle.zip" } else { "$bundle.tar.gz" }
$expected = if ($windowsHost) { '6a6c029bd98cdbe245dbc7305755783d45a31a01a75d4377533f8d88021685dc' }
            else { '68df4958a1b089dc6f70a234e07c7ec818922f83b261ca24f3abf79882b13343' }
$path = Join-Path $reports $archive
if (!(Test-Path $path) -or (Get-FileHash $path -Algorithm SHA256).Hash -ne $expected) {
    Invoke-WebRequest "https://github.com/grafana/k6/releases/download/v1.6.1/$archive" -OutFile $path
}
if ((Get-FileHash $path -Algorithm SHA256).Hash -ne $expected) { throw 'k6 checksum mismatch.' }
$work = Join-Path ([IO.Path]::GetTempPath()) $env:CROWPAY_E2E_DB
if ($windowsHost) {
    Expand-Archive -LiteralPath $path -DestinationPath $work
    $binary = Join-Path $work "$bundle/k6.exe"
} else {
    & tar -xzf $path -C $work
    if ($LASTEXITCODE) { throw 'Cannot extract k6.' }
    $binary = Join-Path $work "$bundle/k6"
}

$api = "http://127.0.0.1:$env:CROWPAY_API_PORT/api/v1"
$csrf = Invoke-RestMethod "$api/auth/csrf" -SessionVariable session
$login = Invoke-RestMethod "$api/auth/login" -WebSession $session -Method Post -Headers @{$csrf.headerName=$csrf.token} -ContentType 'application/json' -Body '{"username":"demo-alex","password":"CrowPayDemo!2026"}'
$recipient = Invoke-RestMethod "$api/payments/p2p/recipient?query=demo-sam" -Headers @{Authorization="Bearer $($login.accessToken)"}
$failed = $false
Push-Location $work
try {
    $env:CROWPAY_LOAD_TOKEN = $login.accessToken
    $env:CROWPAY_RECIPIENT = $recipient.id
    $stages = foreach ($clients in 1,5,10) {
        $env:CROWPAY_CLIENTS = "$clients"
        & $binary run --quiet --no-usage-report (Join-Path $PSScriptRoot 'payments.js') | Out-Host
        if ($LASTEXITCODE) { $failed = $true }
        Get-Content -Raw "stage-$clients.json" | ConvertFrom-Json
    }
    $verified = & $env:CROWPAY_E2E_PSQL @pg -At -f (Join-Path $PSScriptRoot 'verify.sql')
    $balanced = $LASTEXITCODE -eq 0 -and $verified -eq 't'
    $result = @{ stages=$stages; balanced=$balanced } | ConvertTo-Json -Depth 4
    [IO.File]::WriteAllText((Join-Path $reports 'results.json'), $result, [Text.UTF8Encoding]::new($false))
    if ($failed -or !$balanced) { throw 'Load thresholds or ledger verification failed.' }
} finally {
    $env:CROWPAY_LOAD_TOKEN = $null
    $env:CROWPAY_RECIPIENT = $null
    $env:CROWPAY_CLIENTS = $null
    Pop-Location
    Remove-Item -LiteralPath $binary
}

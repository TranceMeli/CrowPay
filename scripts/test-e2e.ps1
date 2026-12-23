param([switch]$MvpAcceptance, [switch]$LoadTest)

$ErrorActionPreference = 'Stop'
if ($LoadTest -and $MvpAcceptance) { throw 'Choose one test suite.' }
if (-not $env:DB_PASSWORD) { throw 'Set DB_PASSWORD before running the tests.' }
$root = Split-Path -Parent $PSScriptRoot
$backend = Join-Path $root 'backend/backend'
$frontend = Join-Path $root 'frontend'
$windowsHost = $env:OS -eq 'Windows_NT'
$pgBin = if ($env:CROWPAY_PG_BIN) { $env:CROWPAY_PG_BIN } elseif ($windowsHost) { 'C:/Program Files/PostgreSQL/19/bin' } else { '/usr/bin' }
$suffix = if ($windowsHost) { '.exe' } else { '' }
$npm = if ($windowsHost) { 'npm.cmd' } else { 'npm' }
$database = 'crowpay_e2e_' + [guid]::NewGuid().ToString('N')
$stage = Join-Path ([IO.Path]::GetTempPath()) $database
New-Item -ItemType Directory -Path $stage | Out-Null
$savedEnvironment = @{}
$reportName = if ($MvpAcceptance) { 'acceptance' } else { 'regression' }
$report = Join-Path $frontend "playwright-report/$reportName.xml"
if ($LoadTest) {
    $report = Join-Path $frontend 'playwright-report/load/results.json'
} else {
    $savedEnvironment['CROWPAY_JUNIT_FILE'] = $env:CROWPAY_JUNIT_FILE
    $env:CROWPAY_JUNIT_FILE = $report
}
if (Test-Path -LiteralPath $report) { Remove-Item -LiteralPath $report }
$environmentNames = @('PGPASSWORD', 'CROWPAY_E2E_DB', 'CROWPAY_E2E_PSQL', 'CROWPAY_E2E_MAIL',
    'PAYFLOW_MAILDIRECTORY', 'SPRING_DATASOURCE_URL', 'SPRING_PROFILES_ACTIVE', 'SERVER_ADDRESS',
    'SERVER_PORT', 'SPRING_DEVTOOLS_RESTART_ENABLED', 'CROWPAY_API_PORT', 'CROWPAY_FRONTEND_ORIGIN')
foreach ($name in $environmentNames) {
    $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}
$env:PGPASSWORD = $env:DB_PASSWORD
$env:CROWPAY_E2E_DB = $database
$env:CROWPAY_E2E_PSQL = Join-Path $pgBin "psql$suffix"
$env:CROWPAY_E2E_MAIL = Join-Path $stage 'mail'
$env:PAYFLOW_MAILDIRECTORY = $env:CROWPAY_E2E_MAIL
$env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:5432/$database"
$env:SPRING_PROFILES_ACTIVE = 'local-mail'
$env:SERVER_ADDRESS = '127.0.0.1'
$env:SERVER_PORT = '0'
$env:SPRING_DEVTOOLS_RESTART_ENABLED = 'false'
$frontendPort = if ($env:CROWPAY_E2E_FRONTEND_PORT) { $env:CROWPAY_E2E_FRONTEND_PORT } else { '5188' }
$env:CROWPAY_FRONTEND_ORIGIN = "http://localhost:$frontendPort"
$created = $false
$boot = $null
try {
    & (Join-Path $pgBin "createdb$suffix") -h localhost -U postgres -T template0 $database
    if ($LASTEXITCODE) { throw 'Could not create the disposable database.' }
    $created = $true
    $log = Join-Path $stage 'backend.log'
    $launch = @{
        FilePath = Join-Path $backend 'mvnw.cmd'
        ArgumentList = '-q','spring-boot:run'
        WorkingDirectory = $backend
        RedirectStandardOutput = $log
        RedirectStandardError = "$log.err"
        PassThru = $true
    }
    if ($windowsHost) {
        $launch.WindowStyle = 'Hidden'
    } else {
        $launch.FilePath = '/bin/sh'
        $launch.ArgumentList = './mvnw','-q','spring-boot:run'
    }
    $boot = Start-Process @launch
    for ($attempt = 0; $attempt -lt 150; $attempt++) {
        $started = Select-String -Path $log -Pattern 'Tomcat started on port (\d+)' | Select-Object -Last 1
        if ($started -or $boot.HasExited) { break }
        Start-Sleep -Seconds 1
    }
    if (-not $started) {
        Get-Content $log -Tail 20
        Get-Content "$log.err" -Tail 20
        throw 'The test backend did not start.'
    }
    $env:CROWPAY_API_PORT = $started.Matches[0].Groups[1].Value
    if ($LoadTest) {
        & "$PSScriptRoot/load/run.ps1"
        return
    }
    Push-Location $frontend
    try {
        if ($MvpAcceptance) {
            & $npm run test:e2e -- --grep '@mvp-acceptance'
        } else {
            & $npm run test:e2e -- --grep-invert '@mvp-acceptance'
        }
        if ($LASTEXITCODE) { throw 'Browser tests failed.' }
    } finally { Pop-Location }
} finally {
    if ($boot -and -not $boot.HasExited) {
        if ($windowsHost) { & taskkill.exe /PID $boot.Id /T /F | Out-Null }
        else { $boot.Kill($true) }
    }
    if ($created) { & (Join-Path $pgBin "dropdb$suffix") --force -h localhost -U postgres $database }
    foreach ($name in $savedEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], 'Process')
    }
}

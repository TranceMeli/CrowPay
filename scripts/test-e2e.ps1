param([switch]$MvpAcceptance)

$ErrorActionPreference = 'Stop'
if (-not $env:DB_PASSWORD) { throw 'Set DB_PASSWORD before running the browser tests.' }
$root = Split-Path -Parent $PSScriptRoot
$backend = Join-Path $root 'backend/backend'
$frontend = Join-Path $root 'frontend'
$pgBin = if ($env:CROWPAY_PG_BIN) { $env:CROWPAY_PG_BIN } else { 'C:/Program Files/PostgreSQL/19/bin' }
$database = 'crowpay_e2e_' + [guid]::NewGuid().ToString('N')
$stage = Join-Path $env:TEMP $database
New-Item -ItemType Directory -Path $stage | Out-Null
$savedEnvironment = @{}
$environmentNames = @('PGPASSWORD', 'CROWPAY_E2E_DB', 'CROWPAY_E2E_PSQL', 'CROWPAY_E2E_MAIL',
    'PAYFLOW_MAILDIRECTORY', 'SPRING_DATASOURCE_URL', 'SPRING_PROFILES_ACTIVE', 'SERVER_ADDRESS',
    'SERVER_PORT', 'SPRING_DEVTOOLS_RESTART_ENABLED', 'CROWPAY_API_PORT', 'CROWPAY_FRONTEND_ORIGIN')
foreach ($name in $environmentNames) {
    $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}
$env:PGPASSWORD = $env:DB_PASSWORD
$env:CROWPAY_E2E_DB = $database
$env:CROWPAY_E2E_PSQL = Join-Path $pgBin 'psql.exe'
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
    & (Join-Path $pgBin 'createdb.exe') -h localhost -U postgres -T template0 $database
    if ($LASTEXITCODE) { throw 'Could not create the disposable database.' }
    $created = $true
    $log = Join-Path $stage 'backend.log'
    $launch = @{
        FilePath = Join-Path $backend 'mvnw.cmd'
        ArgumentList = '-q','spring-boot:run'
        WorkingDirectory = $backend
        RedirectStandardOutput = $log
        RedirectStandardError = "$log.err"
        WindowStyle = 'Hidden'
        PassThru = $true
    }
    $boot = Start-Process @launch
    for ($attempt = 0; $attempt -lt 150; $attempt++) {
        $started = Select-String -Path $log -Pattern 'Tomcat started on port (\d+)' | Select-Object -Last 1
        if ($started -or $boot.HasExited) { break }
        Start-Sleep -Seconds 1
    }
    if (-not $started) {
        Get-Content $log -Tail 20
        throw 'The test backend did not start.'
    }
    $env:CROWPAY_API_PORT = $started.Matches[0].Groups[1].Value
    Push-Location $frontend
    try {
        if ($MvpAcceptance) {
            & npm.cmd run test:e2e -- --grep '@mvp-acceptance'
        } else {
            & npm.cmd run test:e2e -- --grep-invert '@mvp-acceptance'
        }
        if ($LASTEXITCODE) { throw 'Browser tests failed.' }
    } finally { Pop-Location }
} finally {
    if ($boot -and -not $boot.HasExited) { & taskkill.exe /PID $boot.Id /T /F | Out-Null }
    if ($created) { & (Join-Path $pgBin 'dropdb.exe') --force -h localhost -U postgres $database }
    foreach ($name in $environmentNames) {
        [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], 'Process')
    }
}

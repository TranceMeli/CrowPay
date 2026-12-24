param([switch]$Pages, [ValidateSet('success','failure')][string]$Checks)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$groups = [ordered]@{
    Unit = 'frontend/playwright-report/unit.xml'
    Quality = 'frontend/playwright-report/quality.xml'
    Backend = 'backend/backend/target/surefire-reports/TEST-*.xml'
    Browser = 'frontend/playwright-report/regression.xml'
    Acceptance = 'frontend/playwright-report/acceptance.xml'
}
$results = foreach ($group in $groups.Keys) {
    $pattern = Join-Path $root $groups[$group]
    foreach ($file in Get-ChildItem -Path $pattern -File -ErrorAction SilentlyContinue) {
        $report = New-Object System.Xml.XmlDocument
        $report.XmlResolver = $null
        $report.Load($file.FullName)
        $failedBefore = @()
        if (Test-Path "$($file.FullName).first") {
            $first = New-Object System.Xml.XmlDocument
            $first.XmlResolver = $null
            $first.Load("$($file.FullName).first")
            $failedBefore = @($first.SelectNodes('//testcase[failure or error]') | ForEach-Object { $_.GetAttribute('name') })
        }
        foreach ($case in $report.SelectNodes('//testcase')) {
            $problem = $case.SelectSingleNode('failure|error|skipped')
            $status = if (!$problem) { 'Passed' } elseif ($problem.LocalName -eq 'skipped') { 'Skipped' } else { 'Failed' }
            $detail = if ($problem -and !$Pages) { $problem.GetAttribute('message') } else { '' }
            if (!$problem -and $failedBefore -contains $case.GetAttribute('name')) { $status = 'Flaky' }
            $suite = $case.ParentNode.GetAttribute('name').Replace('com.example.backend.', '')
            if ($group -eq 'Quality') { $suite = $case.ParentNode.GetAttribute('hostname') }
            [ordered]@{
                group = if ($group -eq 'Backend' -and $suite -eq 'payment.FinancialIntegrityTests') {
                    'Financial Integrity'
                } else { $group }
                suite = $suite
                name = $case.GetAttribute('name').Replace(' @mvp-acceptance', '')
                status = $status
                detail = $detail.Substring(0, [Math]::Min(1000, $detail.Length))
                time = [double]::Parse($case.GetAttribute('time'), [Globalization.CultureInfo]::InvariantCulture)
                date = if ($Pages) { $file.LastWriteTimeUtc.ToString('yyyy-MM-dd HH:mm') } else { $file.LastWriteTime.ToString('yyyy-MM-dd HH:mm') }
            }
        }
    }
}
# Include only test fields. Raw reports can contain environment variables and logs.
$json = ConvertTo-Json -InputObject @($results) -Compress
$template = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'test-dashboard.html') -Raw -Encoding UTF8
$output = Join-Path $root 'test-dashboard.html'
$env:CROWPAY_REPORT_MODE = if ($Pages) { $Checks } else { 'local' }
if ($Pages) {
    if (!$Checks -or $env:GITHUB_RUN_ID -notmatch '^\d+$' -or $env:GITHUB_SHA -notmatch '^[a-f0-9]{40}$') {
        throw 'Pages requires the check status, run ID and commit SHA.'
    }
    $site = Join-Path $root '_site'
    if (Test-Path $site) { throw 'Use a fresh output directory for Pages.' }
    $gallery = New-Item -ItemType Directory -Path (Join-Path $site 'docs/screenshots') -Force
    foreach ($view in 'wallet','activity','requests','company','ledger') {
        Copy-Item -LiteralPath (Join-Path $root "docs/screenshots/mvp-acceptance-$view.png") -Destination $gallery.FullName
    }
    $repo = 'https://github.com/TranceMeli/CrowPay'
    $template = $template.Replace('href="test.md"', "href=""$repo/blob/$env:GITHUB_SHA/test.md""")
    $output = Join-Path $site 'index.html'
}
$coverage = & (Join-Path $PSScriptRoot 'read-coverage.ps1') -Path (Join-Path $root 'backend/backend/target/site/jacoco/jacoco.xml')
$payload = @{rows = @($results); coverage = $coverage} | ConvertTo-Json -Depth 10 -Compress
$metadata = $payload | node (Join-Path $PSScriptRoot 'quality-gates.mjs')
if ($LASTEXITCODE) { throw 'Could not evaluate quality gates.' }
$html = $template.Replace('/*RESULTS*/[]', $json.Replace('<', '\u003c')).Replace('/*REPORT*/{}', $metadata.Replace('<', '\u003c'))
[IO.File]::WriteAllText($output, $html, [Text.UTF8Encoding]::new($false))
Write-Output "Dashboard with $(@($results).Count) test cases written to $output"

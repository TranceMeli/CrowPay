param([switch]$Pages, [ValidateSet('success','failure')][string]$Checks)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$groups = [ordered]@{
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
        foreach ($case in $report.SelectNodes('//testcase')) {
            $problem = $case.SelectSingleNode('failure|error|skipped')
            $status = if (!$problem) { 'Passed' } elseif ($problem.LocalName -eq 'skipped') { 'Skipped' } else { 'Failed' }
            $detail = if ($problem -and !$Pages) { $problem.GetAttribute('message') } else { '' }
            [ordered]@{
                group = $group
                suite = $case.ParentNode.GetAttribute('name').Replace('com.example.backend.', '')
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
    $summary = "Checks: $Checks · <a href=""$repo/actions/runs/$env:GITHUB_RUN_ID"">Run $env:GITHUB_RUN_ID</a> · Commit $($env:GITHUB_SHA.Substring(0,7)) · UTC"
    $template = $template.Replace('href="test.md"', "href=""$repo/blob/$env:GITHUB_SHA/test.md""")
    $template = $template.Replace('Local report snapshot · Times shown in local time', $summary)
    $output = Join-Path $site 'index.html'
}
$html = $template.Replace('/*RESULTS*/[]', $json.Replace('<', '\u003c'))
[IO.File]::WriteAllText($output, $html, [Text.UTF8Encoding]::new($false))
Write-Output "Dashboard with $(@($results).Count) test cases written to $output"

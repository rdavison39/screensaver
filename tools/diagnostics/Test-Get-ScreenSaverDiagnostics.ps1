Clear-Host
$ErrorActionPreference = 'Stop'
$testDir = Join-Path ([System.IO.Path]::GetTempPath()) ('ScreenSaverDiagnosticScriptTest-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $testDir | Out-Null
$mock = Join-Path $testDir 'mock-adb.ps1'
$env:SS_MOCK_CALLS = Join-Path $testDir 'calls.txt'
@'
$global:LASTEXITCODE = 0
Add-Content -LiteralPath $env:SS_MOCK_CALLS -Value ($args -join ' ')
if ($args -contains 'get-state') { 'device'; return }
if ($args -contains 'dumpsys' -and $args -contains 'package') { 'versionCode=52 versionName=2.10.2-r6-r11'; return }
if ($args -contains 'logcat') { '12-18 event=startup token-secret https://private.invalid'; return }
if ($args -contains 'audio') { 'STREAM_MUSIC index=35 token-secret'; return }
switch ($args[-1]) {
 'no_backup/startup-music-history.json' { '{"sessions":[{"startedAt":1800000000000,"build":52,"trigger":"Normal (start source not detectable)","initialResult":"failed","initialPhase":"target","initialIssue":"NO_DEVICE","accountName":"private-name","initialMessage":"token-secret https://private.invalid"}]}' }
 'no_backup/recent-media-history.ndjson' { '{"at":1800000000000,"k":"photo","a":"abcdefghijklmnop1234567890","m":"automatic","c":true,"cy":2,"pr":"cross_cycle_repeat","secret":"token-secret"}' }
 'no_backup/recent-media-stats.json' { '{"p":2,"pc":1,"px":1,"ls":2,"secret":"token-secret"}' }
 'no_backup/screensaver-diagnostics.txt' { "Eligible photographs: 100`nRecent failure: token-secret" }
 default { $global:LASTEXITCODE = 1 }
}
'@ | Set-Content -LiteralPath $mock -Encoding UTF8
try {
    function Set-Clipboard { param([string]$Value) $global:SS_COPIED = $Value }
    & (Join-Path $PSScriptRoot 'Get-ScreenSaverDiagnostics.ps1') -Tv 'mock-tv' -OutputDirectory $testDir -AdbPath $mock
    $report = Get-ChildItem -LiteralPath $testDir -Filter 'screensaver-diagnostics-*.txt' | Select-Object -First 1
    if (-not $report) { throw 'Report was not saved' }
    $content = Get-Content -LiteralPath $report.FullName -Raw -Encoding UTF8
    foreach ($forbidden in @('token-secret','private-name','https://private.invalid','abcdefghijklmnop1234567890')) {
        if ($content.Contains($forbidden)) { throw "Unsanitized output: $forbidden" }
    }
    if (-not $content.Contains('abcdefghij') -or -not $content.Contains('Eligible photographs: 100')) { throw 'Permitted diagnostic fields missing' }
    if ($global:SS_COPIED -ne $content) { throw 'Clipboard report differs from saved report' }
    $calls = Get-Content -LiteralPath $env:SS_MOCK_CALLS
    if ($calls.Count -ne 8) { throw "Unexpected ADB call count: $($calls.Count)" }
    if (@($calls | Where-Object { $_ -match '\b(install|push|rm|clear|-c)\b' }).Count -ne 0) { throw 'Mutating ADB command found' }
    'Diagnostic script sanitized-output regression passed'
} finally {
    Remove-Item Function:Set-Clipboard -ErrorAction SilentlyContinue
    Remove-Variable SS_COPIED -Scope Global -ErrorAction SilentlyContinue
    Remove-Item Env:SS_MOCK_CALLS -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $testDir -Recurse -Force
}

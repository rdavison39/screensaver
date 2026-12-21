<#
.SYNOPSIS
ScreenSaver R6-R11 read-only diagnostic retrieval (version 1.0-r6-r11).

.DESCRIPTION
Reads diagnostics from the Sony Bravia through ADB without changing the TV, the
Pi, app settings, rotation history or the logcat buffer. It reads only:
  - package identity (versionCode / versionName)
  - no_backup/startup-music-history.json
  - no_backup/recent-media-history.ndjson
  - no_backup/recent-media-stats.json
  - no_backup/screensaver-diagnostics.txt
  - existing logcat tag counts for ScreenSaverVolume, SpotifyR4, ScreenSaverVideo
    and ScreenSaverDiscovery (never logcat -c)
  - a numeric STREAM_MUSIC index when available
Only explicit safe fields and short asset IDs are written to the report. Raw
history, diagnostic text, logcat messages, names, URLs and tokens are excluded.
It never reads token, relay-key, pairing or credential preference files.
The report is saved automatically beside this script (or in -OutputDirectory),
copied to the clipboard and confirmed with a green completion message.

.PARAMETER Tv
ADB device serial or host:port (default 192.168.0.38:5555).

.PARAMETER OutputDirectory
Optional directory for the saved report. Defaults to this script's folder.
#>
[CmdletBinding()]
param(
    [string]$Tv = '192.168.0.38:5555',
    [string]$OutputDirectory = '',
    [string]$AdbPath = ''
)
Clear-Host
$ErrorActionPreference = 'Stop'
$scriptName = 'ScreenSaver read-only diagnostic retrieval'
$scriptVersion = '1.0-r6-r11'
$package = 'ca.thedavisons.screensaver'
$adb = if ($AdbPath) { $AdbPath } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe' }
if (-not (Test-Path -LiteralPath $adb)) { throw "adb not found: $adb" }
if ([string]::IsNullOrWhiteSpace($OutputDirectory)) { $OutputDirectory = $PSScriptRoot }
if ([string]::IsNullOrWhiteSpace($OutputDirectory)) { $OutputDirectory = Split-Path -Parent $MyInvocation.MyCommand.Path }
if (-not (Test-Path -LiteralPath $OutputDirectory)) { New-Item -ItemType Directory -Path $OutputDirectory | Out-Null }

Write-Host "$scriptName $scriptVersion" -ForegroundColor Cyan
Write-Host "Device: $Tv  -  read-only capture (no logcat clearing, no settings or data changes)"
$state = (& $adb -s $Tv get-state 2>&1 | Out-String).Trim()
if ($LASTEXITCODE -ne 0 -or $state -ne 'device') { throw "TV not connected or not authorized ($Tv): $state" }

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$reportPath = Join-Path $OutputDirectory ("screensaver-diagnostics-$stamp.txt")
$lines = New-Object System.Collections.Generic.List[string]
function Add-Section {
    param([string]$Title, [string]$Body)
    $lines.Add('') | Out-Null
    $lines.Add("==== $Title ====") | Out-Null
    if ([string]::IsNullOrWhiteSpace($Body)) { $lines.Add('Unavailable') | Out-Null }
    else { foreach ($line in ($Body -split "`r?`n")) { $lines.Add($line) } }
}

$lines.Add("$scriptName $scriptVersion") | Out-Null
$lines.Add("Generated: $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss zzz')") | Out-Null
$lines.Add("Device: $Tv") | Out-Null
$lines.Add('Read-only capture: package identity, whitelisted diagnostic history files, existing logcat lines and STREAM_MUSIC excerpt. No sensitive preference or token files are read.') | Out-Null

Write-Host 'Reading package identity...'
$identity = (& $adb -s $Tv shell dumpsys package $package 2>$null | Out-String)
$identityLines = @($identity -split "`r?`n" | Where-Object { $_ -match 'versionCode=|versionName=|firstInstallTime=|lastUpdateTime=' } | ForEach-Object { $_.Trim() })
Add-Section 'Package identity' ($identityLines -join "`n")

# Only the four literal paths below may be read from app storage. Raw values are
# never copied into the report; each section is rebuilt from an explicit field list.
function Read-AppFile([string]$relative) {
    $allowed = @('no_backup/startup-music-history.json','no_backup/recent-media-history.ndjson',
        'no_backup/recent-media-stats.json','no_backup/screensaver-diagnostics.txt')
    if ($relative -cnotin $allowed) { throw 'Path is not whitelisted' }
    $value = (& $adb -s $Tv exec-out run-as $package cat $relative 2>$null | Out-String)
    if ($LASTEXITCODE -ne 0) { return '' }
    return $value
}
function Safe-Enum($value) {
    $s = [string]$value
    $allowed = @('Test/continuous','Settings Start now','Normal (start source not detectable)',
        'started','failed','not_attempted','unconfirmed','profile','playlists','target','play','not_reached',
        'TIMEOUT','NETWORK','TLS','AUTH','PERMISSION','NO_DEVICE','RATE_LIMIT','RESPONSE','OTHER',
        'playing','paused','no_player','later_start_accepted','later_start_failed',
        'playing_observed_later','recovery_requested','resume_accepted','resume_failed',
        'photo','video','automatic','offline','manual_next','manual_previous','history_replay',
        'forced_video','continuous_test','suite_test','new_in_cycle','cross_cycle_repeat',
        'same_cycle_repeat_automatic','same_cycle_repeat_offline','unknown','not_applicable',
        'new_asset_in_cycle','cross_cycle_asset_repeat','same_cycle_asset_repeat',
        'first_footage','new_footage','partial_overlap','repeated_footage','unmeasured')
    if ($s -cin $allowed) { return $s }
    return 'Unavailable'
}
function Safe-Number($value) {
    $s = [string]$value
    if ($s -cmatch '^-?[0-9]{1,18}$') { return $s }
    return 'Unavailable'
}
function Safe-Id($value) {
    $s = [string]$value
    if ($s -cnotmatch '^[A-Za-z0-9_.:-]{1,128}$') { return 'Unavailable' }
    return $s.Substring(0,[Math]::Min(10,$s.Length))
}

$startupLines = New-Object System.Collections.Generic.List[string]
try {
    $startup = Read-AppFile 'no_backup/startup-music-history.json' | ConvertFrom-Json
    foreach ($s in @($startup.sessions) | Select-Object -First 20) {
        $startupLines.Add(('at={0} build={1} trigger={2} initial={3} phase={4} issue={5} sent={6} observed={7} recovery={8}' -f
            (Safe-Number $s.startedAt),(Safe-Number $s.build),(Safe-Enum $s.trigger),(Safe-Enum $s.initialResult),
            (Safe-Enum $s.initialPhase),(Safe-Enum $s.initialIssue),([bool]$s.initialPlayRequestSent),
            (Safe-Enum $s.observedPlayback),(Safe-Enum $s.recoveryResult))) | Out-Null
    }
} catch { }
Add-Section 'Sanitized music startups (no names, messages or URLs)' ($startupLines -join "`n")

$recentLines = New-Object System.Collections.Generic.List[string]
$recentRaw = Read-AppFile 'no_backup/recent-media-history.ndjson'
foreach ($line in @($recentRaw -split "`r?`n" | Select-Object -Last 500)) {
    try {
        $e = $line | ConvertFrom-Json
        $recentLines.Add(('at={0} type={1} asset={2} mode={3} counted={4} cycle={5} photo={6} video={7} footage={8} startMs={9} endMs={10} overlapMs={11}' -f
            (Safe-Number $e.at),(Safe-Enum $e.k),(Safe-Id $e.a),(Safe-Enum $e.m),([bool]$e.c),
            (Safe-Number $e.cy),(Safe-Enum $e.pr),(Safe-Enum $e.va),(Safe-Enum $e.vf),
            (Safe-Number $e.s0),(Safe-Number $e.s1),(Safe-Number $e.ov))) | Out-Null
    } catch { }
}
Add-Section 'Sanitized recent media (short IDs only)' ($recentLines -join "`n")

$statLines = New-Object System.Collections.Generic.List[string]
try {
    $stats = Read-AppFile 'no_backup/recent-media-stats.json' | ConvertFrom-Json
    foreach ($key in @('p','pc','pn','px','pa','po','pu','pk','pm','pf','pnc','pr','vc','vn','vx','va','vu','v1','v2','v3','v4','v5','vf','vt','vr','nc','ls','fp','fv')) {
        if ($null -ne $stats.$key) { $statLines.Add("${key}=$(Safe-Number $stats.$key)") | Out-Null }
    }
} catch { }
Add-Section 'Sanitized cumulative counters' ($statLines -join "`n")

$exportLines = New-Object System.Collections.Generic.List[string]
$exportRaw = Read-AppFile 'no_backup/screensaver-diagnostics.txt'
foreach ($line in @($exportRaw -split "`r?`n")) {
    if ($line -match '^\s*(Eligible photographs|Stored photographs eligible for this source|Shuffle cycle|Shuffle displayed|Shuffle remaining):\s*([0-9]+(?: of [0-9]+)?)\s*$') {
        $exportLines.Add("$($matches[1]): $($matches[2])") | Out-Null
    }
}
Add-Section 'Sanitized app export counters' ($exportLines -join "`n")

# Retain only approved tag counts, never raw logcat messages.
$log = (& $adb -s $Tv logcat -d -v time -s ScreenSaverVolume SpotifyR4 ScreenSaverVideo ScreenSaverDiscovery 2>$null | Out-String)
$logLines = @($log -split "`r?`n" | Select-Object -Last 400)
$tagCounts = @('ScreenSaverVolume','SpotifyR4','ScreenSaverVideo','ScreenSaverDiscovery' | ForEach-Object {
    $tag = $_
    '{0}: {1}' -f $tag,@($logLines | Where-Object { $_ -match (':\s*' + [regex]::Escape($tag) + ':') }).Count
})
Add-Section 'Existing logcat tag counts (buffer not cleared)' ($tagCounts -join "`n")

$audio = (& $adb -s $Tv shell dumpsys audio 2>$null | Out-String)
$audioLines = @($audio -split "`r?`n" | Where-Object { $_ -match 'STREAM_MUSIC' } | Select-Object -First 1 | ForEach-Object {
    if ($_ -match '(?i)(?:index|volume)\s*[:=]\s*([0-9]{1,3})') { "STREAM_MUSIC index=$($matches[1])" }
})
Add-Section 'STREAM_MUSIC numeric snapshot' ($audioLines -join "`n")

$text = ($lines -join "`r`n")
[System.IO.File]::WriteAllText($reportPath, $text, (New-Object System.Text.UTF8Encoding($false)))
Set-Clipboard -Value $text

Write-Host ''
Write-Host ("OK  {0} {1} complete - report saved and copied to clipboard." -f $scriptName, $scriptVersion) -ForegroundColor Green
Write-Host ("Report: {0}" -f $reportPath) -ForegroundColor Green


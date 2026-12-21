<#
.SYNOPSIS
ScreenSaver R6-R12 (53) three-startup qualification and 2-hour monitoring (v2.1-r6-r12).
Tooling correction: AS-01 R6-R12 version validation/report labels; AS-02 Phase 3 statistics baseline,
baseline timestamp and observed-event window aligned to the extended monitoring period only.

.DESCRIPTION
Read-only with respect to application data, settings, rotation history, logs and the Pi. Qualification
uses KEYCODE_HOME to reset the idle timer before each natural startup. Phase 4 opens
the installed settings activity for System Health screenshots/D-pad checks and return HOME.
Never clears logcat, launches the screensaver, changes settings, resets history, switches Spotify
accounts, rebuilds, reinstalls, modifies the Pi, commits or pushes.

.PARAMETER BaselineOnly
Runs Phase 1 only (read-only validation) and exits.
.PARAMETER StartupOnly
Runs three natural startup qualifications, saves the report and exits before extended monitoring.
.PARAMETER NoPhase4
Skips the Phase 4 device interactions (still writes the report and clipboard).
#>
[CmdletBinding()]
param(
    [string]$Tv = '192.168.0.38:5555',
    [int]$ExpectedVersionCode = 53,
    [string]$ExpectedVersionName = '2.10.2-r6-r12',
    [string]$ExpectedSha256 = '6D60F10ECB5FC16E135B611F39EF634AE1D49BA450E732AC0A2F3A9A5EF12326',
    [int]$IdleTimeoutSeconds = 300,
    [int]$StartupWaitSeconds = 480,
    [int]$StartupCheckSeconds = 120,
    [int]$MonitorMinutes = 120,
    [int]$SampleSeconds = 30,
    [int]$MaxStartupVolume = 35,
    [string]$PiSsh = 'RaspberryPi-Home',
    [string]$OutputDirectory = '',
    [string]$AdbPath = '',
    [switch]$BaselineOnly,
    [switch]$StartupOnly,
    [switch]$NoPhase4
)

Clear-Host
$ErrorActionPreference = 'Stop'
$scriptName = 'ScreenSaver R6-R12 (53) physical acceptance and monitoring'
$scriptVersion = '2.1-r6-r12'
$pkg = 'ca.thedavisons.screensaver'
$adb = if ($AdbPath) { $AdbPath } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe' }
if (-not (Test-Path -LiteralPath $adb)) { throw "adb not found: $adb" }
$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
if ([string]::IsNullOrWhiteSpace($OutputDirectory)) {
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $OutputDirectory = Join-Path $repoRoot ("working_files\reports\R6_R12_53_PHYSICAL_ACCEPTANCE_$stamp")
}
if (-not (Test-Path -LiteralPath $OutputDirectory)) { New-Item -ItemType Directory -Path $OutputDirectory | Out-Null }
$shotDir = Join-Path $OutputDirectory 'screenshots'
if (-not (Test-Path -LiteralPath $shotDir)) { New-Item -ItemType Directory -Path $shotDir | Out-Null }
$uiDir = Join-Path $OutputDirectory 'ui'
if (-not (Test-Path -LiteralPath $uiDir)) { New-Item -ItemType Directory -Path $uiDir | Out-Null }
$transcriptPath = Join-Path $OutputDirectory 'transcript.txt'
$eventLogPath = Join-Path $OutputDirectory 'events.log'
$presentationCsv = Join-Path $OutputDirectory 'presentations.csv'
$sampleCsv = Join-Path $OutputDirectory 'samples.csv'
$reportPath = Join-Path $OutputDirectory 'ACCEPTANCE_REPORT.md'
$reportTextPath = Join-Path $OutputDirectory 'ACCEPTANCE_REPORT.txt'
$scriptStartedAt = Get-Date
try { $Host.UI.RawUI.WindowTitle = "$scriptName $scriptVersion - $Tv" } catch { }
Start-Transcript -Path $transcriptPath -Force | Out-Null

function Write-Log {
    param([string]$Text, [string]$Color = 'Gray')
    $line = "[{0}] {1}" -f (Get-Date -Format 'HH:mm:ss'), $Text
    Write-Host $line -ForegroundColor $Color
    Add-Content -LiteralPath $eventLogPath -Value $line -Encoding UTF8
}
function Test-StartupQualification {
    param([bool]$Volume, [bool]$Spotify, [bool]$Photo, [bool]$Video, [bool]$Overlay, [bool]$Diagnostics)
    return ($Volume -and $Spotify -and $Photo -and $Video -and $Overlay -and $Diagnostics)
}
function Get-PostQualificationMode {
    param([bool]$StartupOnly)
    if ($StartupOnly) { return 'startup-report' }
    return 'extended-monitor'
}
function Test-HealthVersionLabel {
    param([string]$Text)
    # R6-R12 (53) build label rendered in System Health (BuildConfig.VERSION_NAME).
    return [bool]($Text -match '2\.10\.2-r6-r12')
}
function Get-MonitoringEventBoundary {
    param($BaselineStats, [int64]$BaselineDeviceSec, [int64]$BaselineHostMs)
    $seq = [int64]0
    if ($null -ne $BaselineStats -and $BaselineStats.ContainsKey('ls') -and $null -ne $BaselineStats['ls']) {
        $seq = [int64]$BaselineStats['ls']
    }
    return [pscustomobject]@{
        BaselineSeq = $seq
        BaselineMs = [int64]($BaselineDeviceSec * 1000)
        BaselineHostMs = [int64]$BaselineHostMs
    }
}
function Test-MonitoringEvent {
    param($Event, $Boundary)
    if ($null -eq $Event -or $null -eq $Boundary) { return $false }
    $seq = [int64]0
    if ($null -ne $Event.Seq) { $seq = [int64]$Event.Seq }
    if ($Boundary.BaselineSeq -gt 0 -and $seq -gt 0) { return ($seq -gt $Boundary.BaselineSeq) }
    $at = [int64]0
    if ($null -ne $Event.At) { $at = [int64]$Event.At }
    return ($at -gt $Boundary.BaselineMs)
}
function Split-MonitoringWindow {
    param($Events, $Boundary)
    $monitoring = New-Object System.Collections.Generic.List[object]
    $qualification = New-Object System.Collections.Generic.List[object]
    foreach ($ev in $Events) {
        if (Test-MonitoringEvent -Event $ev -Boundary $Boundary) { $monitoring.Add($ev) }
        else { $qualification.Add($ev) }
    }
    return [pscustomobject]@{ Monitoring = $monitoring.ToArray(); Qualification = $qualification.ToArray() }
}
function Invoke-Adb {
    param([string[]]$Arguments)
    $out = & $adb -s $Tv @Arguments 2>&1 | Out-String
    return [pscustomobject]@{ Output = $out; ExitCode = $LASTEXITCODE }
}
function Get-DeviceEpoch {
    $r = Invoke-Adb @('shell', 'date', '+%s')
    $s = ($r.Output -replace '[^0-9]', '')
    if ($s.Length -gt 0) { return [int64]$s }
    return [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
}
Write-Log "$scriptName $scriptVersion started $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss zzz') TV=$Tv" 'Cyan'
Write-Log "Qualification sends HOME before each idle interval; no dream launch, logcat clear or data reset" 'DarkGray'
Write-Log "Report folder: $OutputDirectory" 'DarkGray'

$conn = (Invoke-Adb @('get-state')).Output.Trim()
if ($conn -ne 'device') { throw "TV not connected or not authorized ($Tv): $conn" }
$deviceEpochStart = Get-DeviceEpoch
$hostEpochStart = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()

$pkgDump = (Invoke-Adb @('shell', 'dumpsys', 'package', $pkg)).Output
$verCode = if ($pkgDump -match 'versionCode=(\d+)') { [int]$Matches[1] } else { -1 }
$verName = if ($pkgDump -match 'versionName=([^\s]+)') { $Matches[1] } else { '' }
$firstInstall = if ($pkgDump -match 'firstInstallTime=([^\r\n]+)') { $Matches[1].Trim() } else { '' }
$lastUpdate = if ($pkgDump -match 'lastUpdateTime=([^\r\n]+)') { $Matches[1].Trim() } else { '' }
$pmPath = ((Invoke-Adb @('shell', 'pm', 'path', $pkg)).Output -replace 'package:', '').Trim()
$apkHash = ''
if ($pmPath) { $apkHash = ((Invoke-Adb @('shell', 'sha256sum', $pmPath)).Output -split '\s+')[0] }
$identityOk = ($verCode -eq $ExpectedVersionCode) -and ($verName -eq $ExpectedVersionName) -and
    ($apkHash -match '^[0-9a-fA-F]+$') -and ($apkHash.ToUpper() -eq $ExpectedSha256.ToUpper())
Write-Log "Package $pkg versionCode=$verCode versionName=$verName firstInstallTime=$firstInstall lastUpdateTime=$lastUpdate" 'White'
Write-Log "Installed APK SHA-256: $apkHash (expected $ExpectedSha256) identityOK=$identityOk" $(if ($identityOk) { 'Green' } else { 'Red' })
function Get-AudioState {
    $raw = (Invoke-Adb @('shell', 'dumpsys', 'audio')).Output
    $lines = $raw -split "`r?`n"
    $idx = -1
    for ($i = 0; $i -lt $lines.Count; $i++) { if ($lines[$i] -match '^-\s*STREAM_MUSIC:') { $idx = $i; break } }
    $muted = $null; $vol = $null; $dev = ''
    if ($idx -ge 0) {
        for ($j = $idx; $j -lt [Math]::Min($lines.Count, $idx + 10); $j++) {
            $l = $lines[$j]
            if ($j -gt $idx -and $l -match '^-\s*STREAM_') { break }
            if ($l -match 'Muted:\s*(\w+)') { $muted = $Matches[1] -eq 'true' }
            if ($l -match 'streamVolume:\s*(-?\d+)') { $vol = [int]$Matches[1] }
            if ($l -match 'Devices:\s*(.+)$') { $dev = $Matches[1].Trim() }
        }
    }
    return [pscustomobject]@{ Muted = $muted; Volume = $vol; Devices = $dev }
}
function Get-MemInfo {
    $raw = (Invoke-Adb @('shell', 'dumpsys', 'meminfo', $pkg)).Output
    $total = -1; $java = -1; $native = -1
    if ($raw -match 'TOTAL:\s*(\d+)') { $total = [int]$Matches[1] }
    if ($raw -match 'Java Heap:\s*(\d+)') { $java = [int]$Matches[1] }
    if ($raw -match 'Native Heap:\s*(\d+)') { $native = [int]$Matches[1] }
    $procId = (Invoke-Adb @('shell', 'pidof', $pkg)).Output.Trim()
    return [pscustomobject]@{ Pid = $procId; TotalKb = $total; JavaKb = $java; NativeKb = $native }
}
function Get-PowerDreamSettings {
    $raw = (Invoke-Adb @('shell', 'dumpsys', 'power')).Output
    $r = [ordered]@{}
    foreach ($k in @('mWakefulness', 'mScreenOffTimeoutSetting', 'mDreamsEnabledSetting', 'mDreamsActivateOnSleepSetting',
            'mDreamsActivateOnDockSetting', 'mDreamsSupportedConfig', 'mUserActivitySummary', 'mLastWakeTime')) {
        if ($raw -match ([regex]::Escape($k) + '=([^\r\n]+)')) { $r[$k] = $Matches[1].Trim() } else { $r[$k] = 'Unavailable' }
    }
    $sec = (Invoke-Adb @('shell', 'settings', 'list', 'secure')).Output
    foreach ($k in @('screensaver_enabled', 'screensaver_activate_on_sleep', 'screensaver_activate_on_dock', 'screensaver_components')) {
        $m = [regex]::Match($sec, '(?m)^' + [regex]::Escape($k) + '=(.*)$')
        $r[$k] = if ($m.Success) { $m.Groups[1].Value.Trim() } else { 'Unavailable' }
    }
    $timeout = if ($r['mScreenOffTimeoutSetting'] -match '^\d+$') { [int]$r['mScreenOffTimeoutSetting'] } else { -1 }
    $r['TimeoutSeconds'] = $timeout / 1000.0
    return $r
}
function Read-AppFileText {
    param([string]$Relative)
    $allowed = @('no_backup/startup-music-history.json', 'no_backup/recent-media-history.ndjson',
        'no_backup/recent-media-stats.json', 'no_backup/screensaver-diagnostics.txt',
        'shared_prefs/video_rotation_v3.xml', 'shared_prefs/immich_prefs.xml',
        'shared_prefs/spotify_music.xml', 'shared_prefs/spotify_startup_volume.xml',
        'shared_prefs/video_span_history_v1.xml')
    if ($Relative -cnotin $allowed) { throw "Path not whitelisted: $Relative" }
    $r = & $adb -s $Tv exec-out run-as $pkg cat $Relative 2>$null | Out-String
    if ($LASTEXITCODE -ne 0) { return '' }
    return ($r -replace "`0", '')
}
function Get-PrefMap {
    param([string]$XmlText)
    $map = @{}
    if ([string]::IsNullOrWhiteSpace($XmlText)) { return $map }
    try {
        [xml]$x = $XmlText
        foreach ($node in @($x.map.ChildNodes | Where-Object { $_.NodeType -eq 'Element' })) {
            $name = $node.GetAttribute('name')
            if ($node.HasAttribute('value')) { $map[$name] = $node.GetAttribute('value') } else { $map[$name] = $node.InnerText }
        }
    } catch { }
    return $map
}
function Get-MediaSessionState {
    $raw = (Invoke-Adb @('shell', 'dumpsys', 'media_session')).Output
    $pkgSpot = 'com.spotify.tv.android'
    $m = [regex]::Match($raw, '(?s)package=' + [regex]::Escape($pkgSpot) + '\s+active=(true|false).*?state=PlaybackState \{state=(\d+)')
    if (-not $m.Success) { return [pscustomobject]@{ Active = $false; State = -1; Name = 'unavailable' } }
    $st = [int]$m.Groups[2].Value
    $name = switch ($st) { 2 { 'paused' } 3 { 'playing' } 6 { 'buffering' } 1 { 'stopped' } 0 { 'none' } default { "state$st" } }
    return [pscustomobject]@{ Active = ($m.Groups[1].Value -eq 'true'); State = $st; Name = $name }
}
function Get-SanitizedSettings {
    $out = [ordered]@{}
    $im = Get-PrefMap (Read-AppFileText 'shared_prefs/immich_prefs.xml')
    $out['Immich configured'] = [bool]($im['immich_server_url'])
    if ($im.ContainsKey('photo_source')) { $out['Photo source'] = $im['photo_source'] }
    foreach ($k in @('smart_rotation', 'immich_shuffle', 'immich_interval_seconds', 'refresh_minutes', 'video_enabled', 'video_every', 'video_seconds', 'video_duration_mode')) {
        if ($im.ContainsKey($k)) { $out[$k] = $im[$k] }
    }
    $sm = Get-PrefMap (Read-AppFileText 'shared_prefs/spotify_music.xml')
    if ($sm.ContainsKey('enabled')) { $out['Spotify enabled'] = $sm['enabled'] }
    if ($sm.ContainsKey('playlist')) { $out['Spotify playlist id present'] = [bool]$sm['playlist'] }
    if ($sm.ContainsKey('account_id')) { $out['Spotify account paired'] = [bool]$sm['account_id'] }
    $sv = Get-PrefMap (Read-AppFileText 'shared_prefs/spotify_startup_volume.xml')
    if ($sv.ContainsKey('maximum')) { $out['Startup volume maximum'] = $sv['maximum'] }
    return $out
}
function Format-SettingsSummary {
    param($Settings)
    $parts = @()
    foreach ($k in $Settings.Keys) {
        $v = $Settings[$k]
        if ($v -is [bool]) { $v = if ($v) { 'yes' } else { 'no' } }
        $parts += "$k=$v"
    }
    return ($parts -join '; ')
}
function Get-VideoState {
    $map = Get-PrefMap (Read-AppFileText 'shared_prefs/video_rotation_v3.xml')
    $cycles = @()
    foreach ($key in @($map.Keys | Where-Object { $_ -like 'cycle:*' -and $_ -ne 'cycle:keys' })) {
        try { $row = $map[$key] | ConvertFrom-Json } catch { continue }
        $cycles += [pscustomobject]@{
            Cycle = [int]$row.number; Seen = @($row.seen).Count; Recent = @($row.recent).Count; Key = $key
        }
    }
    $primary = $cycles | Sort-Object Cycle -Descending | Select-Object -First 1
    $nowMs = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $defActive = 0; $defStored = 0
    foreach ($key in @($map.Keys | Where-Object { $_ -like 'deferred:*' -and $_ -ne 'deferred:keys' })) {
        try { $rows = @($map[$key] | ConvertFrom-Json) } catch { continue }
        $defStored += $rows.Count
        foreach ($r in $rows) { try { if ([int64]$r[1] -gt $nowMs) { $defActive++ } } catch { } }
    }
    $qActive = 0; $qStored = 0
    foreach ($key in @($map.Keys | Where-Object { $_ -like 'quarantine:*' -and $_ -ne 'quarantine:keys' })) {
        try { $rows = @($map[$key] | ConvertFrom-Json) } catch { continue }
        $qStored += $rows.Count
        foreach ($r in $rows) { try { if ([int64]$r[1] -gt $nowMs) { $qActive++ } } catch { } }
    }
    $spanAssets = 0; $spanIntervals = 0; $spanMs = 0L
    foreach ($key in @($map.Keys | Where-Object { $_ -like 'spans:*' -and $_ -ne 'spans:keys' })) {
        $parsed = $null
        try { $parsed = ConvertFrom-Json -InputObject $map[$key] } catch { continue }
        if ($null -eq $parsed) { continue }
        $spanRows2 = @()
        if (($parsed -is [System.Array]) -and ($parsed.Count -ge 2) -and ($parsed[0] -is [string])) { $spanRows2 = @(, $parsed) }
        else { $spanRows2 = @($parsed) }
        foreach ($row in $spanRows2) {
            try {
                $spanAssets++
                foreach ($seg in @($row[1])) {
                    $spanIntervals++
                    # Each stored segment is [sourceStartMs, durationMs]; covered time is the duration.
                    $spanMs += [int64]$seg[1]
                }
            } catch { }
        }
    }
    $opp = ''
    foreach ($key in @($map.Keys | Where-Object { $_ -like 'opportunity:*' -and $_ -ne 'opportunity:keys' })) { $opp = $map[$key]; break }
    $oPlayed = -1; $oDeferred = -1; $oFailed = -1; $oPending = $null
    if ($opp) {
        try {
            $o = $opp | ConvertFrom-Json
            $oPlayed = [int]$o.played; $oDeferred = [int]$o.deferred; $oFailed = [int]$o.failed; $oPending = [bool]$o.pending
        } catch { }
    }
    return [pscustomobject]@{
        Cycle = if ($primary) { $primary.Cycle } else { -1 }
        Seen = if ($primary) { $primary.Seen } else { -1 }
        Recent = if ($primary) { $primary.Recent } else { -1 }
        DeferredActive = $defActive; DeferredStored = $defStored
        QuarantineActive = $qActive; QuarantineStored = $qStored
        FootageAssets = $spanAssets; FootageIntervals = $spanIntervals; FootageMs = $spanMs
        OpportunitiesPlayed = $oPlayed; OpportunitiesDeferred = $oDeferred
        OpportunitiesFailed = $oFailed; OpportunityPending = $oPending
        RawPresent = ($map.Count -gt 0)
    }
}
function Get-RecentStats {
    $text = Read-AppFileText 'no_backup/recent-media-stats.json'
    $s = @{}
    if (-not [string]::IsNullOrWhiteSpace($text)) {
        try {
            $o = $text | ConvertFrom-Json
            foreach ($p in $o.PSObject.Properties) { $s[$p.Name] = $p.Value }
        } catch { }
    }
    return $s
}
function Get-StatVal { param($S, [string]$K) if ($S.ContainsKey($K) -and $null -ne $S[$K]) { return [int64]$S[$K] } return [int64]0 }
function Get-RecentEntries {
    $text = Read-AppFileText 'no_backup/recent-media-history.ndjson'
    $list = New-Object System.Collections.Generic.List[object]
    foreach ($line in @($text -split "`r?`n")) {
        if ([string]::IsNullOrWhiteSpace($line)) { continue }
        try {
            $e = $line | ConvertFrom-Json
            if ($e.at -and $e.a) { $list.Add($e) }
        } catch { }
    }
    return $list
}
function Get-StartupSessions {
    $text = Read-AppFileText 'no_backup/startup-music-history.json'
    $list = New-Object System.Collections.Generic.List[object]
    if (-not [string]::IsNullOrWhiteSpace($text)) {
        try {
            $o = $text | ConvertFrom-Json
            foreach ($s in @($o.sessions)) { $list.Add($s) }
        } catch { }
    }
    return @($list | Sort-Object -Property @{ Expression = { [int64]$_.startedAt }; Descending = $true })
}
$audioBase = Get-AudioState
Write-Log ("Audio baseline: STREAM_MUSIC muted={0} volume={1} devices={2}" -f $audioBase.Muted, $audioBase.Volume, $audioBase.Devices) 'White'
$initialVolumeOk = ($audioBase.Muted -eq $false) -and ($audioBase.Volume -gt $MaxStartupVolume)
Write-Log ("Initial unmuted volume above {0}: {1}" -f $MaxStartupVolume, $initialVolumeOk) $(if ($initialVolumeOk) { 'Green' } else { 'Yellow' })
$memBase = Get-MemInfo
Write-Log ("Memory baseline: pid={0} totalPssKb={1} javaHeapKb={2} nativeHeapKb={3}" -f $memBase.Pid, $memBase.TotalKb, $memBase.JavaKb, $memBase.NativeKb) 'White'
$powerBase = Get-PowerDreamSettings
$timeoutOk = ([Math]::Abs([double]$powerBase.TimeoutSeconds - $IdleTimeoutSeconds) -lt 1) -and
    ($powerBase['mDreamsEnabledSetting'] -eq 'true') -and ($powerBase['mDreamsActivateOnSleepSetting'] -eq 'true') -and
    ($powerBase['screensaver_enabled'] -eq '1') -and ($powerBase['screensaver_components'] -match 'screensaver.MyDreamService')
Write-Log ("Inactivity timeout: screen_off_timeout={0} s; dreamsEnabled={1}; activateOnSleep={2}; screensaver_enabled={3}; component={4}; expected={5} s -> {6}" -f
    $powerBase.TimeoutSeconds, $powerBase['mDreamsEnabledSetting'], $powerBase['mDreamsActivateOnSleepSetting'],
    $powerBase['screensaver_enabled'], $powerBase['screensaver_components'], $IdleTimeoutSeconds,
    $(if ($timeoutOk) { 'OK' } else { 'MISMATCH (reported, not changed)' })) $(if ($timeoutOk) { 'Green' } else { 'Red' })
$settingsBase = Get-SanitizedSettings
Write-Log ("Settings baseline (sanitized): " + (Format-SettingsSummary $settingsBase)) 'White'
$videoBase = Get-VideoState
Write-Log ("Video rotation baseline: cycle={0} seen={1} recent={2} deferred={3}active/{4}stored quarantine={5}active/{6}stored footageAssets={7} intervals={8} coveredMs={9} opportunities played={10} deferred={11} failed={12} pending={13}" -f
    $videoBase.Cycle, $videoBase.Seen, $videoBase.Recent, $videoBase.DeferredActive, $videoBase.DeferredStored,
    $videoBase.QuarantineActive, $videoBase.QuarantineStored, $videoBase.FootageAssets, $videoBase.FootageIntervals,
    $videoBase.FootageMs, $videoBase.OpportunitiesPlayed, $videoBase.OpportunitiesDeferred, $videoBase.OpportunitiesFailed,
    $videoBase.OpportunityPending) 'White'
$statsBase = Get-RecentStats
$entriesBase = Get-RecentEntries
$startupBase = Get-StartupSessions
Write-Log ("Diagnostics baseline: recent stats keys={0}; NDJSON entries={1}; startup sessions={2}" -f $statsBase.Count, $entriesBase.Count, $startupBase.Count) 'White'
if ($statsBase.Count -gt 0) {
    $sbKeys = @('p', 'pc', 'pn', 'px', 'pa', 'po', 'pu', 'pk', 'pm', 'pf', 'pnc', 'vc', 'vn', 'vx', 'va', 'vu', 'v1', 'v2', 'v3', 'v4', 'v5', 'vf', 'vt', 'vr', 'nc', 'ls', 'ok')
    $sb = @()
    foreach ($k in $sbKeys) { if ($statsBase.ContainsKey($k)) { $sb += "$k=$($statsBase[$k])" } }
    Write-Log ("Cumulative stats baseline: " + ($sb -join ' ')) 'White'
}
$exportBaseText = Read-AppFileText 'no_backup/screensaver-diagnostics.txt'
$exportStamp = 'missing'
if ($exportBaseText -match '(?m)^(?:ScreenSaver|Report generated|Generated|Version)[^\r\n]*') { $exportStamp = $Matches[0].Trim() }
Write-Log ("On-device export present={0} first line: {1}" -f ([bool]$exportBaseText), $exportStamp) 'DarkGray'

# Read-only readiness: Spotify prefs + reachability, Immich/VideoPrep via Pi docker health (never starts playback).
$ready = [ordered]@{}
$ready['Spotify app package'] = [bool]((Invoke-Adb @('shell', 'pm', 'path', 'com.spotify.tv.android')).Output -match 'package:')
try {
    $sp = Invoke-WebRequest -Uri 'https://api.spotify.com/v1/me/player' -Method Get -TimeoutSec 8 -UseBasicParsing -ErrorAction Stop
    $ready['Spotify API reachable'] = $true
} catch {
    $code = $null
    if ($_.Exception.Response -and $_.Exception.Response.StatusCode) { $code = [int]$_.Exception.Response.StatusCode }
    $ready['Spotify API reachable'] = ($code -eq 401) -or ($code -eq 403) -or ($code -eq 200)
}
$ready['Spotify configured enabled'] = ($settingsBase.Contains('Spotify enabled') -and ($settingsBase['Spotify enabled'] -eq 'true'))
$ready['Spotify playlist selected'] = [bool]$settingsBase['Spotify playlist id present']
$ready['Spotify account paired'] = [bool]$settingsBase['Spotify account paired']
$piOk = $false; $piDetail = 'not checked'
try {
    $piOut = & ssh -o BatchMode=yes -o ConnectTimeout=8 $PiSsh "docker ps --format '{{.Names}} {{.Status}}'" 2>&1 | Out-String
    $piOk = ($piOut -match 'immich_server.*Up') -and ($piOut -match 'video-prep.*Up') -and ($piOut -match 'healthy')
    $piDetail = (@($piOut -split "`r?`n" | Where-Object { $_ -match 'immich_server|video-prep|healthy|unhealthy' } | ForEach-Object { $_.Trim() }) -join ' | ')
} catch { $piDetail = "SSH failed: $($_.Exception.Message)" }
$ready['Immich container healthy (Pi)'] = ($piDetail -match 'immich_server.*healthy')
$ready['VideoPrep container healthy (Pi)'] = ($piDetail -match 'video-prep.*healthy')
$ready['Pi docker detail'] = $piDetail
foreach ($k in $ready.Keys) {
    $v = $ready[$k]
    if ($v -is [bool]) { $v = if ($v) { 'yes' } else { 'no' } }
    Write-Log ("Readiness: $k = $v") $(if (($ready[$k] -is [bool]) -and (-not $ready[$k])) { 'Yellow' } else { 'Gray' })
}
$baselineEpochMs = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
$baselineEndEpoch = Get-DeviceEpoch
Write-Log "Phase 1 baseline complete." 'Cyan'
if ($BaselineOnly) {
    Write-Host ''
    Write-Host ("OK  $scriptName $scriptVersion baseline-only validation complete.") -ForegroundColor Green
    Stop-Transcript | Out-Null
    exit 0
}
# ---- Phase 2/3: passive natural startup and two-hour monitoring ------------------
$seenLog = New-Object 'System.Collections.Generic.HashSet[string]'
$seenCrashBlocks = New-Object 'System.Collections.Generic.HashSet[string]'
$windowSeen = New-Object 'System.Collections.Generic.HashSet[string]'
$windowEvents = New-Object System.Collections.Generic.List[object]
$samples = New-Object System.Collections.Generic.List[object]
$startup = $null
$startupAtMs = [int64]0
$dreamEndEpoch = [double]0
$firstPhotoAtMs = [int64]0
$firstVideoAtMs = [int64]0
$firstVideoLogEpoch = [double]0
$settledEvidence = $null
$gateEvidence = $null
$prepareEvidence = $null
$startupManualVolumeObserved = $false
$overlayShown = $false
$overlayDismissed = $false
$overlayUpdates = 0
$overlayScreenshot = $false
$restoreLines = New-Object System.Collections.Generic.List[string]
$crashEvents = New-Object System.Collections.Generic.List[object]
$videoLogCounts = @{}
foreach ($k in @('rotation_selected', 'rotation_presented', 'rotation_presented_fallback', 'rotation_deferred', 'video_incompatible',
        'rotation_service_unavailable', 'preparation_failed', 'prep_response_failed', 'recovery_probe')) { $videoLogCounts[$k] = 0 }
$spotifyLogCounts = @{}
$maxVolumePostStartup = -1
$firstPlaybackEpoch = [double]0
$playbackPlayingSamples = 0; $playbackPausedSamples = 0; $playbackOtherSamples = 0
$playbackInterruptions = 0; $playbackRecoveries = 0
$lastPlaybackState = ''
$pidAtStart = ''
$pidChanges = New-Object System.Collections.Generic.List[string]
$dominantPid = ''
$sessionStartup = $null
$monitorStartedAt = Get-Date
$monitorCoverageStartMs = [int64]0
$monitorCoverageEndMs = [int64]0
$adbErrors = 0
$monitorBoundary = $null
$monitorEventsLive = New-Object System.Collections.Generic.List[object]

function Get-NewLogEvents {
    param([double]$SinceEpoch)
    $raw = (Invoke-Adb @('logcat', '-d', '-v', 'epoch', '-s', 'ScreenSaverDiscovery', 'ScreenSaverVolume', 'SpotifyR4', 'ScreenSaverVideo', 'MyDreamService')).Output
    $result = @()
    foreach ($line in ($raw -split "`r?`n")) {
        $m = [regex]::Match($line, '^\s*(\d+(?:\.\d+)?)\s+(\d+)\s+(\d+)\s+[VDIWEF]\s+([\w.-]+)\s*:\s?(.*)$')
        if (-not $m.Success) { continue }
        $ep = [double]$m.Groups[1].Value
        if ($ep -lt ($SinceEpoch - 1.5)) { continue }
        $key = $line.Trim()
        if (-not $seenLog.Add($key)) { continue }
        $result += [pscustomobject]@{ Epoch = $ep; Pid = [int]$m.Groups[2].Value; Tag = $m.Groups[4].Value; Message = $m.Groups[5].Value; Raw = $key }
    }
    return $result
}
function Get-NewCrashEvents {
    $raw = (Invoke-Adb @('logcat', '-b', 'crash', '-d', '-v', 'epoch')).Output
    $blocks = [regex]::Split($raw, '(?=FATAL EXCEPTION)')
    foreach ($b in $blocks) {
        if ($b -notmatch 'FATAL EXCEPTION') { continue }
        if ($b -notmatch [regex]::Escape($pkg)) { continue }
        if ($b -notmatch ('Process:\s*' + [regex]::Escape($pkg).Replace('\ ', '\s*'))) { continue }
        $key = $b.Trim()
        if ($seenCrashBlocks.Add($key)) {
            $em = [regex]::Match($key, '^\s*(\d+(?:\.\d+)?)')
            $ep = if ($em.Success) { [double]$em.Groups[1].Value } else { 0.0 }
            $crashEvents.Add([pscustomobject]@{ Epoch = $ep; Text = ($key.Substring(0, [Math]::Min(300, $key.Length)) -replace '\s+', ' ') })
            Add-Content -LiteralPath (Join-Path $OutputDirectory 'crash-events.log') -Value $key -Encoding UTF8
        }
    }
}
function Process-LogEvents {
    param($Events)
    foreach ($e in $Events) {
        $prefix = 'LOG'; $color = 'Gray'
        $msg = $e.Message
        if ($e.Tag -eq 'ScreenSaverDiscovery' -and $msg -match '^event=startup' -and $msg -notmatch 'component=setup') {
            if (-not $script:startup) { $script:startup = $e; $prefix = 'DREAM-START'; $color = 'Cyan' }
        } elseif ($e.Tag -eq 'MyDreamService' -and $msg -match '^onDreamingStopped') {
            if ($script:startup -and $script:dreamEndEpoch -eq 0) {
                $script:dreamEndEpoch = $e.Epoch; $prefix = 'DREAM-END'; $color = 'Yellow'
                Add-Content -LiteralPath $eventLogPath -Value ("DREAM END observed at device epoch {0:N3}" -f $e.Epoch) -Encoding UTF8
            }
        } elseif ($e.Tag -eq 'ScreenSaverVolume') {
            $prefix = 'VOLUME'; $color = 'Gray'
            if ($msg -match '^OverlayShown\b') { $script:overlayShown = $true }
            if ($msg -match '^OverlayDismissed\b') { $script:overlayDismissed = $true }
            if ($msg -match '^OverlayUpdated\b') { $script:overlayUpdates++ }
            if ($msg -match '^Manual volume change observed') { $script:startupManualVolumeObserved = $true }
            if ($msg -match '^Prepare: configuredMaximum=(\d+) current=(-?\d+) muted=(\w+)') {
                $script:prepareEvidence = [pscustomobject]@{ Epoch = $e.Epoch; Maximum = [int]$Matches[1]; Original = [int]$Matches[2]; Muted = ($Matches[3] -eq 'true'); Text = $msg }
                $color = 'White'
            } elseif ($msg -match '^Settled: configuredMaximum=(\d+) target=(-?\d+) actual=(-?\d+) steps=(\d+) receiverOverride=(\w+) durationMs=(\d+)') {
                $script:settledEvidence = [pscustomobject]@{ Epoch = $e.Epoch; Maximum = [int]$Matches[1]; Target = [int]$Matches[2]; Actual = [int]$Matches[3]; Steps = [int]$Matches[4]; ReceiverOverride = ($Matches[5] -eq 'true'); DurationMs = [int64]$Matches[6]; Text = $msg }
                $color = 'Green'
            } elseif ($msg -match '^PlaybackGate: musicAutostart=(\w+) videoAutostart=(\w+)(?: outcome=(\w+)| diagnostic=(.*))?') {
                $script:gateEvidence = [pscustomobject]@{ Epoch = $e.Epoch; MusicAutostart = ($Matches[1] -eq 'true'); VideoAutostart = ($Matches[2] -eq 'true'); Outcome = [string]$Matches[3]; Diagnostic = [string]$Matches[4]; Text = $msg; Released = ($Matches[1] -eq 'true') }
                if ($script:gateEvidence.Released -and $script:firstPlaybackEpoch -eq 0) { $script:firstPlaybackEpoch = $e.Epoch }
                $color = if ($script:gateEvidence.Released) { 'Green' } else { 'Yellow' }
            } elseif ($msg -match '(?i)restor') { $script:restoreLines.Add(("{0:N3} {1}" -f $e.Epoch, $msg)); $color = 'Cyan' }
            elseif ($msg -match '^Aborted:') { $color = 'Red' }
        } elseif ($e.Tag -eq 'SpotifyR4') {
            $prefix = 'SPOTIFY'; $color = 'Gray'
            if ($msg -match 'operation=([A-Z]+)\s+outcome=(\w+)') {
                $op = $Matches[1] + ':' + $Matches[2]
                if (-not $script:spotifyLogCounts.ContainsKey($op)) { $script:spotifyLogCounts[$op] = 0 }
                $script:spotifyLogCounts[$op]++
                if ($Matches[2] -ne 'accepted') { $color = 'Yellow' }
            }
        } elseif ($e.Tag -eq 'ScreenSaverVideo') {
            $prefix = 'VIDEO'; $color = 'Gray'
            if ($msg -match '^rotation_selected\b') { $script:videoLogCounts['rotation_selected']++ }
            elseif ($msg -match '^rotation_presented\b') {
                if ($msg -match 'fallback=true') { $script:videoLogCounts['rotation_presented_fallback']++; $color = 'Yellow' }
                else { $script:videoLogCounts['rotation_presented']++; $color = 'Green' }
                if ($script:firstVideoLogEpoch -eq 0 -or $e.Epoch -lt $script:firstVideoLogEpoch) { $script:firstVideoLogEpoch = $e.Epoch }
            } elseif ($msg -match '^rotation_deferred\b') { $script:videoLogCounts['rotation_deferred']++; $color = 'Cyan' }
            elseif ($msg -match '^video_incompatible\b') { $script:videoLogCounts['video_incompatible']++; $color = 'Magenta' }
            elseif ($msg -match '^rotation_service_unavailable\b') { $script:videoLogCounts['rotation_service_unavailable']++; $color = 'Yellow' }
            elseif ($msg -match '^preparation_failed\b') { $script:videoLogCounts['preparation_failed']++; $color = 'Yellow' }
            elseif ($msg -match '^prep_response\b.*reason=') { $script:videoLogCounts['prep_response_failed']++; $color = 'Yellow' }
            elseif ($msg -match '^recovery_probe') { $script:videoLogCounts['recovery_probe']++; $color = 'Yellow' }
        }
        if ($prefix -ne 'LOG' -and $prefix -ne 'SPOTIFY') {
            $t = [DateTimeOffset]::FromUnixTimeMilliseconds([int64]($e.Epoch * 1000)).ToLocalTime().ToString('HH:mm:ss.fff')
            if ($prefix -eq 'VIDEO' -and $videoLogCounts['rotation_selected'] -gt 0 -and $msg -notmatch '^rotation_presented|^rotation_deferred|^video_incompatible|^rotation_service_unavailable|^preparation_failed|^prep_response|^recovery_probe') { continue }
            Add-Content -LiteralPath $eventLogPath -Value ("{0} {1} [{2}] {3}" -f $t, $prefix, $e.Tag, $msg) -Encoding UTF8
            if ($color -ne 'Gray') { Write-Host ("  {0} {1} [{2}] {3}" -f $t, $prefix, $e.Tag, $msg) -ForegroundColor $color }
        }
    }
}
function Update-PresentationWindow {
    if ($script:startupAtMs -le 0) { return }
    $entries = Get-RecentEntries
    foreach ($e in $entries) {
        $at = [int64]$e.at
        if ($at -lt ($script:startupAtMs - 5000)) { continue }
        $eid = [string]$e.eid
        if ([string]::IsNullOrWhiteSpace($eid)) { $eid = "seq$($e.seq)-$at-$($e.a)" }
        if (-not $script:windowSeen.Add($eid)) { continue }
        $kind = 'photo'; if ($e.k) { $kind = [string]$e.k }
        $mode = 'automatic'; if ($e.m) { $mode = [string]$e.m }
        $cyc = 0; if ($null -ne $e.cy) { $cyc = [int]$e.cy }
        $pr = ''; if ($e.pr) { $pr = [string]$e.pr }
        $va = ''; if ($e.va) { $va = [string]$e.va }
        $vf = ''; if ($e.vf) { $vf = [string]$e.vf }
        $seq = 0; if ($null -ne $e.seq) { $seq = [int64]$e.seq }
        $ov = -1; if ($null -ne $e.ov) { $ov = [int64]$e.ov }
        $s0 = -1; if ($null -ne $e.s0) { $s0 = [int64]$e.s0 }
        $s1 = -1; if ($null -ne $e.s1) { $s1 = [int64]$e.s1 }
        $companion = $false; if ($e.cp) { $companion = [bool]$e.cp }
        $fallback = $false; if ($e.fb) { $fallback = [bool]$e.fb }
        $counted = [bool]$e.c
        $obj = [pscustomobject]@{
            At = $at; Kind = $kind; Asset = [string]$e.a; Mode = $mode; Counted = $counted
            Cycle = $cyc; PhotoRepeat = $pr; VideoAsset = $va; VideoFootage = $vf
            Seq = $seq; OverlapMs = $ov; SegStartMs = $s0; SegEndMs = $s1
            Companion = $companion; Fallback = $fallback
        }
        $script:windowEvents.Add($obj)
        if ($null -ne $script:monitorBoundary -and (Test-MonitoringEvent -Event $obj -Boundary $script:monitorBoundary)) {
            $script:monitorEventsLive.Add($obj)
        }
        if ($kind -eq 'photo' -and ($script:firstPhotoAtMs -eq 0 -or $at -lt $script:firstPhotoAtMs)) { $script:firstPhotoAtMs = $at }
        if ($kind -eq 'video' -and $counted -and ($script:firstVideoAtMs -eq 0 -or $at -lt $script:firstVideoAtMs)) { $script:firstVideoAtMs = $at }
        $csvLine = "$at,$kind,$($e.a),$mode,$counted,$cyc,$pr,$va,$vf,$seq,$ov,$s0,$s1,$companion,$fallback"
        Add-Content -LiteralPath $script:presentationCsv -Value $csvLine -Encoding UTF8
    }
}
function Save-Screenshot {
    param([string]$Name)
    $path = Join-Path $script:shotDir ("$Name.png")
    $err = Join-Path $script:shotDir ("$Name.err.txt")
    try {
        $p = Start-Process -FilePath $script:adb -ArgumentList @('-s', $script:Tv, 'exec-out', 'screencap', '-p') -RedirectStandardOutput $path -RedirectStandardError $err -NoNewWindow -PassThru -Wait
        if (Test-Path -LiteralPath $err) { Remove-Item -LiteralPath $err -Force -ErrorAction SilentlyContinue }
        if (Test-Path -LiteralPath $path) { return [bool]((Get-Item -LiteralPath $path).Length -gt 1000) }
    } catch { }
    return $false
}
function Get-UiDump {
    param([string]$Name)
    $null = Invoke-Adb @('shell', 'uiautomator', 'dump', '/data/local/tmp/ss-ui.xml')
    $r = Invoke-Adb @('exec-out', 'cat', '/data/local/tmp/ss-ui.xml')
    $xmlText = $r.Output
    $path = Join-Path $script:uiDir ("$Name.xml")
    if ($xmlText -match '<hierarchy') {
        [System.IO.File]::WriteAllText($path, $xmlText, (New-Object System.Text.UTF8Encoding($false)))
        try { [xml]$x = $xmlText; return $x } catch { return $null }
    }
    return $null
}
function Get-UiTexts {
    param($XmlDoc)
    $texts = New-Object System.Collections.Generic.List[string]
    if ($null -eq $XmlDoc) { return $texts }
    foreach ($n in $XmlDoc.SelectNodes('//node')) {
        foreach ($a in @('text', 'content-desc')) {
            $v = $n.GetAttribute($a)
            if ($v) { $texts.Add($v) }
        }
    }
    return $texts
}
function Get-FocusedUiNode {
    param($XmlDoc)
    if ($null -eq $XmlDoc) { return $null }
    $n = $XmlDoc.SelectSingleNode('//node[@focused="true"]')
    return $n
}
function Get-FocusedUiLabel {
    param($Node)
    if ($null -eq $Node) { return '' }
    $t = $Node.GetAttribute('text'); $d = $Node.GetAttribute('content-desc')
    if ($t) { return $t }
    if ($d) { return $d }
    return ''
}
function Send-Key {
    param([string]$Key)
    $null = Invoke-Adb @('shell', 'input', 'keyevent', $Key)
}
function Write-StartupFailureReport {
    param([string]$Reason)
    Write-Log "FAIL: mandatory startup acceptance failed: $Reason. Extended monitoring and Phase 4 will not run." 'Red'
    $snapshotTime = Get-Date -Format 'yyyy-MM-dd HH:mm:ss zzz'
    $audioNow = Get-AudioState
    $videoNow = Get-VideoState
    $statsNow = Get-RecentStats
    $sessionsNow = Get-StartupSessions
    $sessionNow = @($sessionsNow | Where-Object {
        $script:startupAtMs -gt 0 -and [int64]$_.startedAt -ge ($script:startupAtMs - 15000)
    } | Select-Object -First 1)
    $s = if ($sessionNow.Count -gt 0) { $sessionNow[0] } else { $null }
    $logPath = Join-Path $OutputDirectory 'startup-failure-logcat.txt'
    $audioPath = Join-Path $OutputDirectory 'startup-failure-audio.txt'
    $startupPath = Join-Path $OutputDirectory 'startup-failure-history.json'
    $statsPath = Join-Path $OutputDirectory 'startup-failure-stats.json'
    [System.IO.File]::WriteAllText($logPath,
        (Invoke-Adb @('logcat', '-d', '-v', 'threadtime', '-s', 'ScreenSaverVolume', 'ScreenSaverDiscovery',
            'ScreenSaverVideo', 'SpotifyR4', 'HdmiCecController', 'HdmiControlService')).Output,
        (New-Object System.Text.UTF8Encoding($false)))
    [System.IO.File]::WriteAllText($audioPath,
        (Invoke-Adb @('shell', 'dumpsys', 'audio')).Output,
        (New-Object System.Text.UTF8Encoding($false)))
    [System.IO.File]::WriteAllText($startupPath,
        (Read-AppFileText 'no_backup/startup-music-history.json'),
        (New-Object System.Text.UTF8Encoding($false)))
    [System.IO.File]::WriteAllText($statsPath,
        (Read-AppFileText 'no_backup/recent-media-stats.json'),
        (New-Object System.Text.UTF8Encoding($false)))
    $photoCount = @($windowEvents | Where-Object { $_.Kind -eq 'photo' -and $_.Counted }).Count
    $videoCount = @($windowEvents | Where-Object { $_.Kind -eq 'video' -and $_.Counted }).Count
    $lines = @(
        '# R6-R12 (53) physical startup acceptance - FAIL',
        '',
        "- Captured: $snapshotTime",
        "- Device: $Tv; package versionCode=$verCode versionName=$verName; APK identity=$identityOk",
        "- Failure: $Reason",
        "- Qualification cycle: $startupCycle of 3; prior successful cycles: $($startupCycles.Count)",
        '- Two-hour monitoring was not started; Phase 4 did not run. HOME was sent before qualification to reset the inactivity timer.',
        "- Cycle baseline volume: $($cycleInitialAudio.Volume); current volume: $($audioNow.Volume); muted=$($audioNow.Muted); maximum=$MaxStartupVolume",
        "- Volume prepare: $($prepareEvidence.Text)",
        "- Volume settled: $($settledEvidence.Text)",
        "- Overlay: shown=$overlayShown updated=$overlayUpdates dismissed=$overlayDismissed screenshot=$overlayScreenshot",
        "- Playback gate: $($gateEvidence.Text)",
        "- Startup history: outcome=$($s.volumeOutcome); settled=$($s.volumeSettled); gateReleased=$($s.gateReleased); initialResult=$($s.initialResult); startAttempts=$($s.startAttempts); recoveryAttempts=$($s.recoveryAttempts)",
        "- Counted presentation evidence: photos=$photoCount videos=$videoCount; video rotation cycle=$($videoNow.Cycle) seen=$($videoNow.Seen); cumulative photo=$($statsNow['pc']) video=$($statsNow['vc'])",
        "- Saved evidence: events.log, transcript.txt, presentations.csv, $([IO.Path]::GetFileName($logPath)), $([IO.Path]::GetFileName($audioPath)), $([IO.Path]::GetFileName($startupPath)), $([IO.Path]::GetFileName($statsPath))",
        '- Spotify and VideoPrep causes require their own event evidence; volume outcome alone does not classify them.'
    )
    $reportText = $lines -join "`r`n"
    [System.IO.File]::WriteAllText($reportPath, $reportText, (New-Object System.Text.UTF8Encoding($false)))
    [System.IO.File]::WriteAllText($reportTextPath, $reportText, (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "FAIL report saved: $reportPath" -ForegroundColor Red
    Stop-Transcript | Out-Null
    exit 1
}
if (-not $identityOk) { Write-StartupFailureReport 'Installed APK identity does not match the approved candidate' }
if (-not $timeoutOk) { Write-StartupFailureReport 'Natural idle startup settings do not match the expected configuration' }
foreach ($key in @('Spotify app package', 'Spotify configured enabled', 'Spotify playlist selected',
        'Spotify account paired', 'Immich container healthy (Pi)', 'VideoPrep container healthy (Pi)')) {
    if ($ready[$key] -ne $true) { Write-StartupFailureReport "Baseline readiness failed: $key" }
}
if ($settingsBase['video_enabled'] -ne 'true') { Write-StartupFailureReport 'Video autoplay is disabled in saved settings' }
$startupCycles = New-Object System.Collections.Generic.List[object]
for ($startupCycle = 1; $startupCycle -le 3; $startupCycle++) {
    # HOME ends the preceding dream and resets the natural inactivity timer.
    Write-Log "Qualification $startupCycle/3: HOME starts a fresh five-minute idle interval" 'Cyan'
    Send-Key 'KEYCODE_HOME'
    Start-Sleep -Seconds 2
    $idleStartEpoch = Get-DeviceEpoch
    $cycleInitialAudio = Get-AudioState
    $startup = $null
    $startupAtMs = [int64]0
    $dreamEndEpoch = [double]0
    $firstPhotoAtMs = [int64]0
    $firstVideoAtMs = [int64]0
    $firstVideoLogEpoch = [double]0
    $settledEvidence = $null
    $gateEvidence = $null
    $prepareEvidence = $null
    $sessionStartup = $null
    $startupManualVolumeObserved = $false
    $overlayShown = $false
    $overlayDismissed = $false
    $overlayUpdates = 0
    $overlayScreenshot = $false
    $windowSeen.Clear()
    $windowEvents.Clear()
# Phase 2: wait passively for natural automatic startup.
Write-Log "Phase 2: waiting for natural idle screensaver after HOME (no dream launch; max wait $StartupWaitSeconds s)" 'Yellow'
$pollEpoch = $idleStartEpoch - 2
$waitDeadline = (Get-Date).AddSeconds($StartupWaitSeconds)
$lastWaitPrint = Get-Date
while (-not $startup -and (Get-Date) -lt $waitDeadline) {
    $ev = Get-NewLogEvents -SinceEpoch $pollEpoch
    if ($ev.Count -gt 0) { Process-LogEvents $ev; $pollEpoch = (($ev | Measure-Object -Property Epoch -Maximum).Maximum) - 1 }
    Get-NewCrashEvents
    if ($startup) { break }
    if (((Get-Date) - $lastWaitPrint).TotalSeconds -ge 20) {
        $pw = Get-PowerDreamSettings
        Write-Host ("[{0}] waiting for natural screensaver startup... wakefulness={1} lastUserActivity={2}" -f (Get-Date -Format 'HH:mm:ss'), $pw['mWakefulness'], $pw['mLastUserActivityTime']) -ForegroundColor Yellow
        $lastWaitPrint = Get-Date
    }
    Start-Sleep -Seconds 3
}
$startupDetected = ($null -ne $startup)
if ($startupDetected) {
    $startupAtMs = [int64]($startup.Epoch * 1000)
    $idleElapsed = $startup.Epoch - $idleStartEpoch
    if ($idleElapsed -lt ($IdleTimeoutSeconds - 10)) {
        Write-StartupFailureReport "Automatic startup began after only $([Math]::Round($idleElapsed,1)) seconds of the required $IdleTimeoutSeconds second idle interval"
    }
    $attachDelay = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds() - [int64]$startup.Epoch
    Write-Log ("NATURAL SCREENSAVER STARTUP $startupCycle/3 detected at {0} (device epoch {1:N3}); idle={2:N1}s; attached {3}s after startup" -f
        [DateTimeOffset]::FromUnixTimeMilliseconds($startupAtMs).ToLocalTime().ToString('HH:mm:ss'), $startup.Epoch, $idleElapsed, $attachDelay) 'Green'
    $sessionsNow = Get-StartupSessions
    $cand = @($sessionsNow | Where-Object { [int64]$_.startedAt -ge ($startupAtMs - 15000) -and [int64]$_.startedAt -le ($startupAtMs + 180000) } | Select-Object -First 1)
    if ($cand.Count -gt 0) { $sessionStartup = $cand[0] }
} else {
    Write-Log "FAIL: no natural screensaver startup observed within $StartupWaitSeconds s (no launch was attempted)." 'Red'
    Write-StartupFailureReport "Natural screensaver startup was not observed within $StartupWaitSeconds seconds"
}
$startupCheckDeadline = (Get-Date).AddSeconds($StartupCheckSeconds)
$startupAccepted = $false
Write-Log "Phase 2 startup acceptance: checking volume, playback gate, Spotify, photo and video before any extended monitoring (limit $StartupCheckSeconds s)" 'Cyan'
while ((Get-Date) -lt $startupCheckDeadline) {
    $ev = Get-NewLogEvents -SinceEpoch $pollEpoch
    if ($ev.Count -gt 0) { Process-LogEvents $ev; $pollEpoch = (($ev | Measure-Object -Property Epoch -Maximum).Maximum) - 1 }
    Get-NewCrashEvents
    Update-PresentationWindow
    if ($overlayShown -and -not $overlayDismissed -and -not $overlayScreenshot) {
        $overlayScreenshot = Save-Screenshot ("startup-$startupCycle-volume-overlay")
    }
    if ($dreamEndEpoch -gt 0) { Write-StartupFailureReport 'Screensaver ended before mandatory startup acceptance completed' }
    if ($gateEvidence -and (-not $gateEvidence.MusicAutostart -or -not $gateEvidence.VideoAutostart)) {
        Write-StartupFailureReport "Playback gate denied automatic music/video: $($gateEvidence.Diagnostic)"
    }
    if ($settledEvidence -and $prepareEvidence -and $prepareEvidence.Original -gt $MaxStartupVolume -and $settledEvidence.Actual -gt $MaxStartupVolume) {
        Write-StartupFailureReport "Startup volume settled at $($settledEvidence.Actual), above maximum $MaxStartupVolume"
    }
    if ($settledEvidence -and $prepareEvidence -and $prepareEvidence.Original -le $MaxStartupVolume -and
        $settledEvidence.Actual -gt $prepareEvidence.Original) {
        Write-StartupFailureReport "Startup volume increased from $($prepareEvidence.Original) to $($settledEvidence.Actual)"
    }
    if ($startupManualVolumeObserved) {
        Write-StartupFailureReport 'Volume controller reported an unexpected/manual change during startup'
    }
    $audioNow = Get-AudioState
    $sessionsNow = Get-StartupSessions
    $cand = @($sessionsNow | Where-Object { [int64]$_.startedAt -ge ($startupAtMs - 15000) -and [int64]$_.startedAt -le ($startupAtMs + 180000) } | Select-Object -First 1)
    if ($cand.Count -gt 0) { $sessionStartup = $cand[0] }
    if ($sessionStartup -and $sessionStartup.initialResult -in @('failed', 'not_attempted')) {
        Write-StartupFailureReport "Spotify startup result was $($sessionStartup.initialResult)"
    }
    if ($gateEvidence -and $gateEvidence.Released -and $prepareEvidence -and $prepareEvidence.Original -gt $MaxStartupVolume -and $audioNow.Volume -gt $MaxStartupVolume) {
        Write-StartupFailureReport "STREAM_MUSIC is $($audioNow.Volume) after playback gate release, above maximum $MaxStartupVolume"
    }
    $mediaNow = Get-MediaSessionState
    $photoReady = $firstPhotoAtMs -ge $startupAtMs -and ($firstPhotoAtMs - $startupAtMs) -le 60000
    $videoFromLog = ($firstVideoLogEpoch * 1000) -ge $startupAtMs -and (($firstVideoLogEpoch * 1000) - $startupAtMs) -le 60000
    $videoFromHistory = $firstVideoAtMs -ge $startupAtMs -and ($firstVideoAtMs - $startupAtMs) -le 60000
    $videoReady = $videoFromLog -or $videoFromHistory
    $volumeReady = $prepareEvidence -and $settledEvidence -and $gateEvidence -and
        $gateEvidence.MusicAutostart -and $gateEvidence.VideoAutostart -and
        (($prepareEvidence.Original -gt $MaxStartupVolume -and $settledEvidence.Actual -le $MaxStartupVolume -and $audioNow.Volume -le $MaxStartupVolume) -or
         ($prepareEvidence.Original -le $MaxStartupVolume -and $settledEvidence.Actual -le $prepareEvidence.Original))
    $overlayReady = if ($prepareEvidence -and $prepareEvidence.Original -gt $MaxStartupVolume) {
        $overlayShown -and $overlayDismissed -and $overlayUpdates -gt 0
    } else {
        -not $overlayShown
    }
    $statsNow = Get-RecentStats
    $historyPhoto = @($windowEvents | Where-Object { $_.Kind -eq 'photo' -and $_.Counted }).Count -gt 0
    $historyVideo = @($windowEvents | Where-Object { $_.Kind -eq 'video' -and $_.Counted }).Count -gt 0
    $statsInvariant = $statsNow.ContainsKey('p') -and $statsNow.ContainsKey('pc') -and
        $statsNow.ContainsKey('vc') -and $statsNow.ContainsKey('nc') -and
        ([int64]$statsNow['p'] -eq ([int64]$statsNow['pc'] + [int64]$statsNow['vc'] + [int64]$statsNow['nc']))
    $diagnosticReady = $sessionStartup -and [int]$sessionStartup.build -eq $ExpectedVersionCode -and
        $sessionStartup.volumeOutcome -and $null -ne $sessionStartup.volumeSettled -and
        $historyPhoto -and $historyVideo -and $statsNow['ok'] -and $statsInvariant
    $spotifyReady = $sessionStartup -and $sessionStartup.initialResult -in @('started', 'unconfirmed') -and
        $sessionStartup.observedPlayback -eq 'playing' -and $mediaNow.Name -eq 'playing'
    $accountSwitchSeen = @($spotifyLogCounts.Keys | Where-Object { $_ -like 'ACCOUNT:*' }).Count -gt 0
    if ($accountSwitchSeen) { Write-StartupFailureReport 'Spotify account switching was observed during automatic startup' }
    $startupElapsed = ([DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds() - $startupAtMs) / 1000.0
    if ($startupElapsed -gt 65 -and -not $photoReady) {
        Write-StartupFailureReport 'No counted photo presentation was confirmed within 60 seconds of startup'
    }
    if ($startupElapsed -gt 65 -and -not $videoReady) {
        Write-StartupFailureReport 'No counted video presentation was confirmed within 60 seconds of startup'
    }
    if (Test-StartupQualification -Volume ([bool]$volumeReady) -Spotify ([bool]$spotifyReady) -Photo ([bool]$photoReady) -Video ([bool]$videoReady) -Overlay ([bool]$overlayReady) -Diagnostics ([bool]$diagnosticReady)) {
        $startupAccepted = $true
        Write-Log "Mandatory startup acceptance $startupCycle/3 PASS: volume=$($audioNow.Volume) Spotify=playing photos=true videos=true overlay=$overlayReady" 'Green'
        break
    }
    Start-Sleep -Seconds 3
}
if (-not $startupAccepted) {
    Write-StartupFailureReport "Startup $startupCycle/3 criteria were not all verified within $StartupCheckSeconds seconds (volume=$([bool]$volumeReady) Spotify=$([bool]$spotifyReady) photos=$photoReady videos=$videoReady overlay=$overlayReady diagnostics=$([bool]$diagnosticReady))"
}
$startupCycles.Add([pscustomobject]@{
    Cycle = $startupCycle; IdleSeconds = [Math]::Round($idleElapsed,1); StartedAtMs = $startupAtMs
    StartingVolume = $prepareEvidence.Original; FinalVolume = $settledEvidence.Actual
    VolumeOutcome = $sessionStartup.volumeOutcome; Spotify = $sessionStartup.observedPlayback
    PhotoAtMs = $firstPhotoAtMs; VideoAtMs = if ($firstVideoAtMs -gt 0) { $firstVideoAtMs } else { [int64]($firstVideoLogEpoch * 1000) }
    OverlayShown = $overlayShown; OverlayDismissed = $overlayDismissed; OverlayScreenshot = $overlayScreenshot
})
}
if ((Get-PostQualificationMode -StartupOnly $StartupOnly) -eq 'startup-report') {
    $lines = @('# R6-R12 (53) startup qualification - PASS', '', "Version: $verName ($verCode)", "APK SHA-256: $apkHash")
    foreach ($c in $startupCycles) {
        $lines += "- Startup $($c.Cycle): idle=$($c.IdleSeconds)s; volume=$($c.StartingVolume) -> $($c.FinalVolume) ($($c.VolumeOutcome)); Spotify=$($c.Spotify); photo=yes; video=yes; overlay shown=$($c.OverlayShown) dismissed=$($c.OverlayDismissed) screenshot=$($c.OverlayScreenshot)"
    }
    $lines += 'Two-hour monitoring was not run (-StartupOnly).'
    $reportText = $lines -join "`r`n"
    [System.IO.File]::WriteAllText($reportPath, $reportText, (New-Object System.Text.UTF8Encoding($false)))
    [System.IO.File]::WriteAllText($reportTextPath, $reportText, (New-Object System.Text.UTF8Encoding($false)))
    Write-Log "Three-startup qualification PASS; report: $reportPath" 'Green'
    Stop-Transcript | Out-Null
    exit 0
}
# Phase 3 monitoring baseline: cumulative stats, video state, baseline timestamp and observed event
# window are all aligned to the extended monitoring period only. Startup qualification events are
# excluded (sequence boundary first; device timestamp fallback for legacy entries without a sequence).
$statsMonitorBase = Get-RecentStats
$videoMonitorBase = Get-VideoState
$monitorBaselineDeviceSec = Get-DeviceEpoch
$monitorBaselineHostMs = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
$monitorBaselineMs = [int64]($monitorBaselineDeviceSec * 1000)
$monitorBoundary = Get-MonitoringEventBoundary -BaselineStats $statsMonitorBase -BaselineDeviceSec $monitorBaselineDeviceSec -BaselineHostMs $monitorBaselineHostMs
$monitorBaselineSeq = $monitorBoundary.BaselineSeq
$monitorEventsLive.Clear()
Write-Log ("Phase 3 baseline aligned to monitoring window: stats p={0} ls={1} ok={2}; deviceBaselineMs={3}; video cycle={4} seen={5}" -f (Get-StatVal $statsMonitorBase 'p'), $monitorBaselineSeq, $(if ($statsMonitorBase.ContainsKey('ok')) { $statsMonitorBase['ok'] } else { 'missing' }), $monitorBaselineMs, $videoMonitorBase.Cycle, $videoMonitorBase.Seen) 'DarkGray'
$monitorCoverageStartMs = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
$qualificationDelay = if ($startup) { [Math]::Round(($monitorBaselineDeviceSec - [double]$startup.Epoch), 1) } else { 0.0 }
$sampleIndex = 0
if ($startupDetected) {
    $monitorDeadlineEpoch = (Get-DeviceEpoch) + $MonitorMinutes * 60
    Write-Log ("Phase 3: continuous passive monitoring for {0} minutes after startup acceptance; sample every ~{1} s" -f $MonitorMinutes, $SampleSeconds) 'Cyan'
    Add-Content -LiteralPath $sampleCsv -Value 'sample,elapsedSec,deviceEpoch,pid,totalPssKb,javaKb,nativeKb,volume,muted,devices,spotifyState,spotifyActive,photoObserved,videoObserved,statsP,statsPc,statsVc,videoCycle,videoSeen,defActive,quarActive' -Encoding UTF8
    while ($true) {
        $devNow = Get-DeviceEpoch
        $nowMs = $devNow * 1000
        if ($nowMs -ge ([int64]($monitorDeadlineEpoch * 1000))) { break }
        $sampleIndex++
        try {
            $ev = Get-NewLogEvents -SinceEpoch $pollEpoch
            if ($ev.Count -gt 0) { Process-LogEvents $ev; $pollEpoch = (($ev | Measure-Object -Property Epoch -Maximum).Maximum) - 1 }
            Get-NewCrashEvents
            Update-PresentationWindow
            $audio = Get-AudioState
            $msession = Get-MediaSessionState
            $mem = Get-MemInfo
            $vstate = Get-VideoState
            $stats = Get-RecentStats
            $sessions = Get-StartupSessions
            $cand = @($sessions | Where-Object { [int64]$_.startedAt -ge ($startupAtMs - 15000) -and [int64]$_.startedAt -le ($startupAtMs + 180000) } | Select-Object -First 1)
            if ($cand.Count -gt 0) { $sessionStartup = $cand[0] }
            if ($mem.Pid -and -not $pidAtStart) { $pidAtStart = $mem.Pid; $dominantPid = $mem.Pid }
            if ($mem.Pid -and $dominantPid -and $mem.Pid -ne $dominantPid) {
                $chg = ("sample {0} elapsed {1:N1}s pid {2} -> {3}" -f $sampleIndex, ($nowMs - $startupAtMs) / 1000.0, $dominantPid, $mem.Pid)
                if (-not $pidChanges.Contains($chg)) { $pidChanges.Add($chg); Write-Log "PROCESS CHANGE: $chg (possible restart/crash)" 'Red' }
            }
            if ($null -ne $audio.Volume -and $audio.Volume -gt $maxVolumePostStartup) { $maxVolumePostStartup = [int]$audio.Volume }
            $stateName = $msession.Name
            if ($stateName -eq 'playing') {
                $playbackPlayingSamples++
                if ($firstPlaybackEpoch -eq 0) { $firstPlaybackEpoch = $nowMs / 1000.0 }
            } elseif ($stateName -eq 'paused') { $playbackPausedSamples++ } else { $playbackOtherSamples++ }
            if ($lastPlaybackState -eq 'playing' -and $stateName -ne 'playing') { $playbackInterruptions++ }
            if ($stateName -eq 'playing' -and $lastPlaybackState -in @('paused', 'none', 'stopped')) { $playbackRecoveries++ }
            $lastPlaybackState = $stateName
            $sp = ''; if ($stats.ContainsKey('p')) { $sp = [string]$stats['p'] }
            $spc = ''; if ($stats.ContainsKey('pc')) { $spc = [string]$stats['pc'] }
            $svc = ''; if ($stats.ContainsKey('vc')) { $svc = [string]$stats['vc'] }
            $photoSeen = @($monitorEventsLive | Where-Object { $_.Kind -eq 'photo' }).Count
            $videoSeen = @($monitorEventsLive | Where-Object { $_.Kind -eq 'video' }).Count
            $row = [pscustomobject]@{
                Sample = $sampleIndex; ElapsedSec = [Math]::Round(($nowMs - $startupAtMs) / 1000.0, 1); DeviceEpoch = $devNow
                Pid = $mem.Pid; TotalPssKb = $mem.TotalKb; JavaKb = $mem.JavaKb; NativeKb = $mem.NativeKb
                Volume = $audio.Volume; Muted = $audio.Muted; Devices = $audio.Devices
                SpotifyState = $stateName; SpotifyActive = $msession.Active
                PhotoObserved = $photoSeen; VideoObserved = $videoSeen
                StatsP = $sp; StatsPc = $spc; StatsVc = $svc
                VideoCycle = $vstate.Cycle; VideoSeen = $vstate.Seen; DeferredActive = $vstate.DeferredActive; QuarantineActive = $vstate.QuarantineActive
                At = (Get-Date)
            }
            $samples.Add($row)
            $csv = ('{0},{1},{2},{3},{4},{5},{6},{7},{8},{9},{10},{11},{12},{13},{14},{15},{16},{17},{18},{19},{20}' -f
                $row.Sample, $row.ElapsedSec, $row.DeviceEpoch, $row.Pid, $row.TotalPssKb, $row.JavaKb, $row.NativeKb,
                $row.Volume, $row.Muted, ($row.Devices -replace ',', ';'), $row.SpotifyState, $row.SpotifyActive,
                $row.PhotoObserved, $row.VideoObserved, $row.StatsP, $row.StatsPc, $row.StatsVc,
                $row.VideoCycle, $row.VideoSeen, $row.DeferredActive, $row.QuarantineActive)
            Add-Content -LiteralPath $sampleCsv -Value $csv -Encoding UTF8
            Write-Host ("[{0}] sample {1,3} t+{2,6:N1}s  photos={3} videos={4}  spotify={5}  vol={6}{7}  mem={8}KB  cycle={9} seen={10}  statsP={11}" -f
                (Get-Date -Format 'HH:mm:ss'), $sampleIndex, $row.ElapsedSec, $photoSeen, $videoSeen, $stateName, $audio.Volume,
                $(if ($audio.Muted) { '(muted)' } else { '' }), $mem.TotalKb, $vstate.Cycle, $vstate.Seen, $sp) -ForegroundColor Gray
        } catch {
            $adbErrors++
            Write-Log ("Sample {0} error: {1}" -f $sampleIndex, $_.Exception.Message) 'Red'
        }
        if ($dreamEndEpoch -gt 0) {
            Write-Log ("Screensaver ended during monitoring at device epoch {0:N3} (interruption/early exit)." -f $dreamEndEpoch) 'Yellow'
            break
        }
        $devNow2 = Get-DeviceEpoch
        $remainingInSample = $SampleSeconds - ($devNow2 % $SampleSeconds)
        if ($remainingInSample -lt 2) { $remainingInSample = $SampleSeconds }
        if (($devNow2 * 1000) -lt ([int64]($monitorDeadlineEpoch * 1000))) {
            if ($remainingInSample -gt 2) { Start-Sleep -Seconds ([int]$remainingInSample) } else { Start-Sleep -Seconds 2 }
        }
    }
    try {
        $ev = Get-NewLogEvents -SinceEpoch $pollEpoch
        if ($ev.Count -gt 0) { Process-LogEvents $ev }
        Get-NewCrashEvents
        Update-PresentationWindow
    } catch { $adbErrors++; Write-Log ("Final catch-up error: " + $_.Exception.Message) 'Red' }
    $monitorCoverageEndMs = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $lastElapsed = 0.0; if ($samples.Count -gt 0) { $lastElapsed = [double]$samples[$samples.Count - 1].ElapsedSec }
    Write-Log ("Phase 3 monitoring loop ended: samples={0}, elapsed observed={1:N1} min" -f $samples.Count, ($lastElapsed / 60.0)) 'Cyan'
}
# ---- Analysis of Phase 1-3 evidence ---------------------------------------------
function Get-PercentText { param([int64]$Count, [int64]$Total) if ($Total -le 0) { return 'Unavailable - no counted presentations' } return ('{0:N1}%' -f (100.0 * $Count / $Total)) }
$statsFinal = Get-RecentStats
$videoFinal = Get-VideoState
$sessionsFinal = Get-StartupSessions
if ($null -eq $sessionStartup -and $sessionsFinal.Count -gt 0) {
    $cand2 = @($sessionsFinal | Where-Object { [int64]$_.startedAt -ge ($baselineEpochMs - 120000) -and [int64]$_.startedAt -le ($baselineEpochMs + 900000) } | Select-Object -First 1)
    if ($cand2.Count -gt 0) { $sessionStartup = $cand2[0] }
}
# Phase 3 observed events are restricted to the aligned monitoring window; startup qualification
# events remain available for the Phase 2 startup criteria only.
$monitorSplit = Split-MonitoringWindow -Events $windowEvents -Boundary $monitorBoundary
$monitorEvents = @($monitorSplit.Monitoring)
$qualificationEvents = @($monitorSplit.Qualification)
$photoEntries = @($monitorEvents | Where-Object { $_.Kind -eq 'photo' })
$videoEntries = @($monitorEvents | Where-Object { $_.Kind -eq 'video' })
$qualPhotoEntries = @($qualificationEvents | Where-Object { $_.Kind -eq 'photo' })
$qualVideoEntries = @($qualificationEvents | Where-Object { $_.Kind -eq 'video' })
$qualPhotoAll = $qualPhotoEntries.Count
$qualPhotoCounted = @($qualPhotoEntries | Where-Object { $_.Counted }).Count
$qualPhotoUniqueAll = @($qualPhotoEntries | Select-Object -ExpandProperty Asset -Unique).Count
$qualPhotoCompanion = @($qualPhotoEntries | Where-Object { $_.Companion }).Count
$qualVideoAll = $qualVideoEntries.Count
$qualVideoCounted = @($qualVideoEntries | Where-Object { $_.Counted }).Count
$qualVideoUnmeasured = @($qualVideoEntries | Where-Object { $_.VideoFootage -eq 'unmeasured' -or $_.VideoFootage -eq 'not_applicable' -or $_.VideoFootage -eq '' }).Count
$photoAll = $photoEntries.Count
$photoCounted = @($photoEntries | Where-Object { $_.Counted }).Count
$photoUniqueAll = @($photoEntries | Select-Object -ExpandProperty Asset -Unique).Count
$photoUniqueCounted = @($photoEntries | Where-Object { $_.Counted } | Select-Object -ExpandProperty Asset -Unique).Count
$photoCompanion = @($photoEntries | Where-Object { $_.Companion }).Count
$photoOffline = @($photoEntries | Where-Object { $_.Mode -eq 'offline' -or $_.PhotoRepeat -eq 'same_cycle_repeat_offline' }).Count
$photoSameAuto = @($photoEntries | Where-Object { $_.PhotoRepeat -eq 'same_cycle_repeat_automatic' }).Count
$photoSameOff = @($photoEntries | Where-Object { $_.PhotoRepeat -eq 'same_cycle_repeat_offline' }).Count
$photoCross = @($photoEntries | Where-Object { $_.PhotoRepeat -eq 'cross_cycle_repeat' }).Count
$photoNew = @($photoEntries | Where-Object { $_.PhotoRepeat -eq 'new_in_cycle' }).Count
$photoUnknown = @($photoEntries | Where-Object { $_.PhotoRepeat -eq 'unknown' -or $_.PhotoRepeat -eq '' -or $_.PhotoRepeat -eq 'not_applicable' }).Count
$videoAll = $videoEntries.Count
$videoCounted = @($videoEntries | Where-Object { $_.Counted }).Count
$videoUniqueAssets = @($videoEntries | Where-Object { $_.Counted } | Select-Object -ExpandProperty Asset -Unique).Count
$videoNewAsset = @($videoEntries | Where-Object { $_.VideoAsset -eq 'new_asset_in_cycle' }).Count
$videoCrossAsset = @($videoEntries | Where-Object { $_.VideoAsset -eq 'cross_cycle_asset_repeat' }).Count
$videoSameAsset = @($videoEntries | Where-Object { $_.VideoAsset -eq 'same_cycle_asset_repeat' }).Count
$videoUnknownAsset = @($videoEntries | Where-Object { $_.VideoAsset -eq 'unknown' -or $_.VideoAsset -eq 'not_applicable' -or $_.VideoAsset -eq '' }).Count
$videoFirstFootage = @($videoEntries | Where-Object { $_.VideoFootage -eq 'first_footage' }).Count
$videoNewFootage = @($videoEntries | Where-Object { $_.VideoFootage -eq 'new_footage' }).Count
$videoPartialOverlap = @($videoEntries | Where-Object { $_.VideoFootage -eq 'partial_overlap' }).Count
$videoRepeatedFootage = @($videoEntries | Where-Object { $_.VideoFootage -eq 'repeated_footage' }).Count
$videoUnmeasured = @($videoEntries | Where-Object { $_.VideoFootage -eq 'unmeasured' -or $_.VideoFootage -eq 'not_applicable' -or $_.VideoFootage -eq '' }).Count
$videoOverlapMsSum = 0L; foreach ($v in $videoEntries) { if ($v.OverlapMs -gt 0) { $videoOverlapMsSum += $v.OverlapMs } }
$videoFallbackCount = @($videoEntries | Where-Object { $_.Fallback }).Count
$deltaP = (Get-StatVal $statsFinal 'p') - (Get-StatVal $statsMonitorBase 'p')
$deltaPc = (Get-StatVal $statsFinal 'pc') - (Get-StatVal $statsMonitorBase 'pc')
$deltaPnc = (Get-StatVal $statsFinal 'pnc') - (Get-StatVal $statsMonitorBase 'pnc')
$deltaPn = (Get-StatVal $statsFinal 'pn') - (Get-StatVal $statsMonitorBase 'pn')
$deltaPx = (Get-StatVal $statsFinal 'px') - (Get-StatVal $statsMonitorBase 'px')
$deltaPa = (Get-StatVal $statsFinal 'pa') - (Get-StatVal $statsMonitorBase 'pa')
$deltaPo = (Get-StatVal $statsFinal 'po') - (Get-StatVal $statsMonitorBase 'po')
$deltaPu = (Get-StatVal $statsFinal 'pu') - (Get-StatVal $statsMonitorBase 'pu')
$deltaPk = (Get-StatVal $statsFinal 'pk') - (Get-StatVal $statsMonitorBase 'pk')
$deltaPm = (Get-StatVal $statsFinal 'pm') - (Get-StatVal $statsMonitorBase 'pm')
$deltaPf = (Get-StatVal $statsFinal 'pf') - (Get-StatVal $statsMonitorBase 'pf')
$deltaVc = (Get-StatVal $statsFinal 'vc') - (Get-StatVal $statsMonitorBase 'vc')
$deltaVn = (Get-StatVal $statsFinal 'vn') - (Get-StatVal $statsMonitorBase 'vn')
$deltaVx = (Get-StatVal $statsFinal 'vx') - (Get-StatVal $statsMonitorBase 'vx')
$deltaVa = (Get-StatVal $statsFinal 'va') - (Get-StatVal $statsMonitorBase 'va')
$deltaVu = (Get-StatVal $statsFinal 'vu') - (Get-StatVal $statsMonitorBase 'vu')
$deltaV1 = (Get-StatVal $statsFinal 'v1') - (Get-StatVal $statsMonitorBase 'v1')
$deltaV2 = (Get-StatVal $statsFinal 'v2') - (Get-StatVal $statsMonitorBase 'v2')
$deltaV3 = (Get-StatVal $statsFinal 'v3') - (Get-StatVal $statsMonitorBase 'v3')
$deltaV4 = (Get-StatVal $statsFinal 'v4') - (Get-StatVal $statsMonitorBase 'v4')
$deltaV5 = (Get-StatVal $statsFinal 'v5') - (Get-StatVal $statsMonitorBase 'v5')
$deltaNc = (Get-StatVal $statsFinal 'nc') - (Get-StatVal $statsMonitorBase 'nc')
$statsCompleteFlag = $false; if ($statsFinal.ContainsKey('ok') -and $statsFinal['ok']) { $statsCompleteFlag = $true }
$statsPNow = Get-StatVal $statsFinal 'p'; $statsPcNow = Get-StatVal $statsFinal 'pc'; $statsVcNow = Get-StatVal $statsFinal 'vc'; $statsNcNow = Get-StatVal $statsFinal 'nc'
$statsInvariantOk = ($statsPNow -eq ($statsPcNow + $statsVcNow + $statsNcNow))
$maxSeq = 0L; foreach ($w in $monitorEvents) { if ($w.Seq -gt $maxSeq) { $maxSeq = $w.Seq } }
$seqGaps = 0
$sortedSeq = @($monitorEvents | Where-Object { $_.Seq -gt 0 } | Sort-Object Seq)
for ($i = 1; $i -lt $sortedSeq.Count; $i++) { if (($sortedSeq[$i].Seq - $sortedSeq[$i - 1].Seq) -gt 1) { $seqGaps++ } }
$statsLs = Get-StatVal $statsFinal 'ls'
# The monitoring baseline snapshot and the observed event window share one boundary (sequence
# first, device timestamp fallback), so every post-baseline presentation is expected exactly once.
$excludedQualificationEvents = @($qualificationEvents).Count
$expectedDelta = $monitorEvents.Count
$counterReconciles = ($deltaP -eq $expectedDelta)
$photoCounterReconciles = (($deltaPc + $deltaPnc) -eq $photoAll)
$videoCounterReconciles = ($deltaVc -eq $videoCounted)
$statsBaselinePreexisting = (Get-StatVal $statsBase 'p') -gt 0
$firstPhotoElapsed = -1.0; if ($startupDetected -and $firstPhotoAtMs -gt 0) { $firstPhotoElapsed = ($firstPhotoAtMs - $startupAtMs) / 1000.0 }
$firstVideoElapsed = -1.0; $firstVideoSource = 'none'
if ($startupDetected) {
    $candTimes = @()
    if ($firstVideoAtMs -gt 0) { $candTimes += [int64]$firstVideoAtMs }
    if ($firstVideoLogEpoch -gt 0) { $candTimes += [int64]($firstVideoLogEpoch * 1000) }
    if ($candTimes.Count -gt 0) {
        $earliest = ($candTimes | Measure-Object -Minimum).Minimum
        $firstVideoElapsed = ($earliest - $startupAtMs) / 1000.0
        if ($firstVideoLogEpoch -gt 0 -and ($firstVideoAtMs -eq 0 -or [int64]($firstVideoLogEpoch * 1000) -le $firstVideoAtMs)) { $firstVideoSource = 'logcat rotation_presented' }
        else { $firstVideoSource = 'recent-media video entry' }
    } elseif ($videoLogCounts['rotation_selected'] -gt 0) { $firstVideoSource = 'video selected but no confirmed presentation' }
}
$settledVolume = -1; $volumeOutcome = ''; $volumeOriginal = -1; $volumeTarget = -1; $volumeDurationMs = -1; $volumeSteps = -1; $gateReleased = $null
if ($sessionStartup) {
    if ($null -ne $sessionStartup.volumeSettled) { $settledVolume = [int]$sessionStartup.volumeSettled }
    if ($sessionStartup.volumeOutcome) { $volumeOutcome = [string]$sessionStartup.volumeOutcome }
    if ($null -ne $sessionStartup.volumeOriginal) { $volumeOriginal = [int]$sessionStartup.volumeOriginal }
    if ($null -ne $sessionStartup.volumeTarget) { $volumeTarget = [int]$sessionStartup.volumeTarget }
    if ($null -ne $sessionStartup.volumeDurationMs) { $volumeDurationMs = [int64]$sessionStartup.volumeDurationMs }
    if ($null -ne $sessionStartup.volumeSteps) { $volumeSteps = [int]$sessionStartup.volumeSteps }
    if ($null -ne $sessionStartup.gateReleased) { $gateReleased = [bool]$sessionStartup.gateReleased }
}
if ($settledEvidence) { if ($settledVolume -lt 0) { $settledVolume = $settledEvidence.Actual }; if (-not $volumeOutcome) { $volumeOutcome = 'COMPLETE(log)' } }
if ($gateEvidence) { $gateReleased = $gateEvidence.Released }
$prePlayMaxVol = -1; $prePlayVolOk = $true; $cutoffSec = 1e9; $firstPlayingSampleSec = -1.0
foreach ($sm in $samples) { if ($sm.SpotifyState -eq 'playing') { $firstPlayingSampleSec = [double]$sm.ElapsedSec; break } }
if ($firstPlayingSampleSec -gt 0) { $cutoffSec = $firstPlayingSampleSec }
if ($gateEvidence -and $gateEvidence.Released) { $gsec = $gateEvidence.Epoch - $startup.Epoch; if ($gsec -lt $cutoffSec) { $cutoffSec = $gsec } }
$prePlaySamples = @($samples | Where-Object { $_.ElapsedSec -gt 8 -and $_.ElapsedSec -le $cutoffSec -and $null -ne $_.Volume })
foreach ($sm in $prePlaySamples) { if ([int]$sm.Volume -gt $prePlayMaxVol) { $prePlayMaxVol = [int]$sm.Volume } }
if ($prePlayMaxVol -gt $MaxStartupVolume) { $prePlayVolOk = $false }
$allPostStartupVolsOk = $true
$lateVolSamples = @($samples | Where-Object { $_.ElapsedSec -gt 15 -and $null -ne $_.Volume -and [int]$_.Volume -gt $MaxStartupVolume })
if ($lateVolSamples.Count -gt 0) { $allPostStartupVolsOk = $false }
$settledBeforeGate = $false
if ($settledEvidence -and $gateEvidence) { $settledBeforeGate = ($settledEvidence.Epoch -le $gateEvidence.Epoch) }
elseif ($settledEvidence -and -not $gateEvidence) { $settledBeforeGate = $true }
$volStartupOk = ($settledVolume -ge 0) -and ($settledVolume -le $MaxStartupVolume) -and ($gateReleased -eq $true) -and $prePlayVolOk -and $settledBeforeGate
$sessionTrigger = ''; $sessionInitial = ''; $sessionObserved = ''; $sessionRecovery = ''; $sessionAutostart = $false; $sessionBuild = 0
$sessionStartAttempts = 0; $sessionRecoveryAttempts = 0
if ($sessionStartup) {
    $sessionTrigger = [string]$sessionStartup.trigger; $sessionInitial = [string]$sessionStartup.initialResult
    $sessionObserved = [string]$sessionStartup.observedPlayback; $sessionRecovery = [string]$sessionStartup.recoveryResult
    $sessionAutostart = [bool]$sessionStartup.autostartEnabled; $sessionBuild = [int]$sessionStartup.build
    $sessionStartAttempts = [int]$sessionStartup.startAttempts; $sessionRecoveryAttempts = [int]$sessionStartup.recoveryAttempts
}
$spotifyAutostartOk = ($null -ne $sessionStartup) -and ($sessionTrigger -match '^Normal') -and $sessionAutostart -and
    (($sessionInitial -eq 'started') -or (($sessionInitial -eq 'unconfirmed') -and ($sessionObserved -eq 'playing'))) -and
    ($sessionObserved -eq 'playing')
$accountSwitchSeen = $false
foreach ($k in $spotifyLogCounts.Keys) { if ($k -like 'ACCOUNT:*' -and $k -notlike '*failed') { $accountSwitchSeen = $true } }
$spotifyInterruptionsOk = ($playbackInterruptions -eq 0) -or ($playbackRecoveries -gt 0 -and $lastPlaybackState -eq 'playing')
# Memory analysis
$memSamples = @($samples | Where-Object { $_.TotalPssKb -gt 0 -and $_.Pid -eq $dominantPid })
$memFirst = 0; $memMin = 0; $memMax = 0; $memFinal = 0; $memSlopeMbMin = 0.0; $maxUpRun = 0
if ($memSamples.Count -gt 0) {
    $memFirst = [int]$memSamples[0].TotalPssKb; $memFinal = [int]$memSamples[$memSamples.Count - 1].TotalPssKb
    $memMin = ($memSamples | Measure-Object -Property TotalPssKb -Minimum).Minimum
    $memMax = ($memSamples | Measure-Object -Property TotalPssKb -Maximum).Maximum
    $run = 0
    for ($i = 1; $i -lt $memSamples.Count; $i++) {
        if ([int]$memSamples[$i].TotalPssKb -gt [int]$memSamples[$i - 1].TotalPssKb) { $run++; if ($run -gt $maxUpRun) { $maxUpRun = $run } } else { $run = 0 }
    }
    $n = $memSamples.Count; $sumX = 0.0; $sumY = 0.0; $sumXX = 0.0; $sumXY = 0.0
    for ($i = 0; $i -lt $n; $i++) {
        $x = [double]$memSamples[$i].ElapsedSec / 60.0; $y = [double]$memSamples[$i].TotalPssKb / 1024.0
        $sumX += $x; $sumY += $y; $sumXX += $x * $x; $sumXY += $x * $y
    }
    $denom2 = ($n * $sumXX - $sumX * $sumX)
    if ($denom2 -ne 0) { $memSlopeMbMin = ($n * $sumXY - $sumX * $sumY) / $denom2 }
}
$memGrowthKb = $memFinal - $memMin
$memOk = ($crashEvents.Count -eq 0) -and ($pidChanges.Count -eq 0) -and ($memSamples.Count -gt 0) -and ($memGrowthKb -lt 61440) -and ($maxUpRun -le 12) -and ($memSlopeMbMin -lt 2.0)
$coverageMinutes = 0.0
if ($monitorCoverageEndMs -gt $monitorCoverageStartMs) {
    $coverageMinutes = ($monitorCoverageEndMs - $monitorCoverageStartMs) / 60000.0
}
$dreamEndedEarly = ($dreamEndEpoch -gt 0 -and $coverageMinutes -lt ($MonitorMinutes - 1))
$monitoringCompleteOk = ($startupAccepted -and -not $dreamEndedEarly -and
    $coverageMinutes -ge ($MonitorMinutes - 1) -and $samples.Count -ge 2)
# ---- Phase 4: device completion checks (after monitoring only) ------------------
$p4 = [ordered]@{ Executed = $false; DreamExitOk = $null; RestoreOk = $null; RestoreDetail = ''; HealthOpened = $null; HealthVersionShown = $null
    MediaRotationOpened = $null; PhotoRows = $null; VideoRows = $null; RecentRows = $null; Thumbnails = $null; DpadNav = $null; SelectionChanged = $null
    RetrievalScriptOk = $null; RetrievalReport = ''; Notes = @() }
$exitAudioSequence = New-Object System.Collections.Generic.List[string]
if (-not $NoPhase4) {
    $p4.Executed = $true
    $shotBefore = Save-Screenshot 'monitor-end'
    $dreamStillActive = ($startupDetected -and $dreamEndEpoch -eq 0)
    Write-Log ("Phase 4: screensaver active at monitoring end={0}; screenshot saved={1}" -f $dreamStillActive, $shotBefore) 'Cyan'
    if ($dreamStillActive) {
        $preExitVol = (Get-AudioState)
        $restoreTargetVol = if ($prepareEvidence) { $prepareEvidence.Original } else { $audioBase.Volume }
        $restoreTargetMuted = if ($prepareEvidence) { $prepareEvidence.Muted } else { $audioBase.Muted }
        Write-Log ("Phase 4: exiting screensaver with KEYCODE_HOME; in-session STREAM_MUSIC muted={0} volume={1}; expected restoration target volume={2} muted={3} (pre-startup)" -f $preExitVol.Muted, $preExitVol.Volume, $restoreTargetVol, $restoreTargetMuted) 'Yellow'
        Send-Key 'KEYCODE_HOME'
        $exitDeadline = (Get-Date).AddSeconds(120)
        $endAt = $null
        $endSeen = $false
        while ((Get-Date) -lt $exitDeadline) {
            $evx = Get-NewLogEvents -SinceEpoch $pollEpoch
            if ($evx.Count -gt 0) { Process-LogEvents $evx; $pollEpoch = (($evx | Measure-Object -Property Epoch -Maximum).Maximum) - 1 }
            $ax = Get-AudioState
            $seqLine = ("{0} vol={1} muted={2} dev={3}" -f (Get-Date -Format 'HH:mm:ss'), $ax.Volume, $ax.Muted, $ax.Devices)
            if ($exitAudioSequence.Count -eq 0 -or $exitAudioSequence[$exitAudioSequence.Count - 1] -ne $seqLine) { $exitAudioSequence.Add($seqLine) }
            if ($dreamEndEpoch -gt 0) { if (-not $endSeen) { $endAt = Get-Date }; $endSeen = $true }
            $reachedTarget = ($null -ne $restoreTargetVol) -and ($ax.Volume -eq $restoreTargetVol) -and ($ax.Muted -eq $restoreTargetMuted)
            $stableTarget = $false
            if ($null -ne $restoreTargetVol) {
                $stableCount = @($exitAudioSequence | Where-Object { $_ -match ("vol=" + [regex]::Escape([string]$restoreTargetVol) + "\b") }).Count
                if ($stableCount -ge 2) { $stableTarget = $true }
            }
            if ($endSeen -and $reachedTarget -and $stableTarget) { break }
            if ($endSeen -and $endAt -and ((Get-Date) - $endAt).TotalSeconds -ge 45) { break }
            Start-Sleep -Seconds 2
        }
        $postExitVol = Get-AudioState
        $restoreOk = $null
        if ($null -ne $restoreTargetVol) { $restoreOk = ($postExitVol.Volume -eq $restoreTargetVol) -and ($postExitVol.Muted -eq $restoreTargetMuted) }
        $p4.DreamExitOk = $endSeen
        $p4.RestoreOk = $restoreOk
        $p4.RestoreDetail = ("in-session vol={0} muted={1}; restored post-exit vol={2} muted={3}; expected pre-startup vol={4} muted={5}; observed sequence: {6}; restore log lines: {7}" -f
            $preExitVol.Volume, $preExitVol.Muted, $postExitVol.Volume, $postExitVol.Muted, $restoreTargetVol, $restoreTargetMuted, ($exitAudioSequence -join ' | '), ($restoreLines -join ' || '))
        Write-Log ("Phase 4: dream end observed={0}; volume restored to pre-startup={1} ({2})" -f $endSeen, $restoreOk, $p4.RestoreDetail) $(if ($restoreOk -eq $true) { 'Green' } else { 'Yellow' })
    } else {
        $p4.DreamExitOk = 'not active at end (already ended)'
        $curA = Get-AudioState
        $p4.RestoreDetail = ("screensaver was not active at monitoring end; current STREAM_MUSIC vol={0} muted={1} (pre-dream volume was {2} muted={3})" -f $curA.Volume, $curA.Muted, $audioBase.Volume, $audioBase.Muted)
        if ($audioBase.Volume -ne $null -and $curA.Volume -eq $audioBase.Volume -and $curA.Muted -eq $audioBase.Muted) { $p4.RestoreOk = $true } else { $p4.RestoreOk = $false }
        Write-Log ("Phase 4: " + $p4.RestoreDetail) 'Yellow'
    }
}
if (-not $NoPhase4) {
    Write-Log "Phase 4: opening installed ScreenSaver settings (System Health category) via ADB for view, D-pad, recent-media and thumbnail checks" 'Cyan'
    $null = Invoke-Adb @('shell', 'am', 'start', '-n', "$pkg/.MainActivity", '--ei', 'settings_category', '9')
    Start-Sleep -Seconds 5
    $uiHealth = Get-UiDump 'health'
    $txtHealth = ((Get-UiTexts $uiHealth) -join ' | ')
    $shotHealth = Save-Screenshot 'health-overview'
    $p4.HealthOpened = (($null -ne $uiHealth) -or $shotHealth)
    $p4.HealthVersionShown = Test-HealthVersionLabel -Text $txtHealth
    Write-Log ("Phase 4: System Health UI dump={0} screenshot={1} version-label-shown={2}" -f ($null -ne $uiHealth), $shotHealth, $p4.HealthVersionShown) 'White'
    if (-not $p4.HealthVersionShown -and $txtHealth) { Write-Log ("Phase 4: UI texts sample: " + $txtHealth.Substring(0, [Math]::Min(300, $txtHealth.Length))) 'DarkGray' }
    $dpadLog = New-Object System.Collections.Generic.List[string]
    $rotationOpened = $false
    for ($i = 0; $i -lt 22 -and -not $rotationOpened; $i++) {
        $ui = Get-UiDump ("nav-{0:D2}" -f $i)
        $fl = Get-FocusedUiLabel (Get-FocusedUiNode $ui)
        $dpadLog.Add("[{0}] focus='{1}'" -f $i, $fl)
        if ($fl -match 'Media rotation') {
            Send-Key 'KEYCODE_DPAD_CENTER'
            Start-Sleep -Milliseconds 1800
            $rotationOpened = $true
            break
        }
        if ($i -lt 12) { Send-Key 'KEYCODE_DPAD_RIGHT' } elseif ($i -lt 16) { Send-Key 'KEYCODE_DPAD_DOWN' } else { Send-Key 'KEYCODE_DPAD_RIGHT' }
        Start-Sleep -Milliseconds 300
    }
    if ($rotationOpened) {
        $uiRot = Get-UiDump 'media-rotation-top'
        $txtRot = ((Get-UiTexts $uiRot) -join ' | ')
        $null = Save-Screenshot 'media-rotation-top'
        $p4.MediaRotationOpened = ($txtRot -match 'Media rotation|Photo rotation|Video rotation|Recent media')
        Write-Log ("Phase 4: Media rotation opened via D-pad={0}; pane text present={1}" -f $rotationOpened, $p4.MediaRotationOpened) 'White'
        $seenPhoto = $false; $seenVideo = $false; $seenRecent = $false; $seenThumb = $false
        $shotPhoto = $false; $shotVideo = $false; $shotRecent = $false; $selectionChanged = $false
        for ($i = 1; $i -le 72; $i++) {
            $ui = Get-UiDump ("scroll-{0:D2}" -f $i)
            $joined = ((Get-UiTexts $ui) -join ' | ')
            if ($joined) {
                if ($joined -match 'Photo rotation|Rotation mode') { $seenPhoto = $true }
                if ($joined -match 'Video rotation|Current cycle|Quarantined') { $seenVideo = $true }
                if ($joined -match 'Recent media history|Recent presentations|Selected presentation') { $seenRecent = $true }
                if ($joined -match 'Local cached preview of Photo') { $seenThumb = $true }
                if ($joined -match 'Photo rotation' -and -not $shotPhoto) { $null = Save-Screenshot 'media-rotation-photo'; $shotPhoto = $true }
                if ($joined -match 'Quarantined|Current cycle' -and -not $shotVideo) { $null = Save-Screenshot 'media-rotation-video'; $shotVideo = $true }
                if ($joined -match 'Recent media history' -and -not $shotRecent) { $null = Save-Screenshot 'recent-media-history'; $shotRecent = $true }
                if ($joined -match 'Recent media history' -and -not $selectionChanged) {
                    $fl2 = Get-FocusedUiLabel (Get-FocusedUiNode $ui)
                    if ($fl2 -match 'Photo |Video ' -and $fl2 -match 'cycle') {
                        Send-Key 'KEYCODE_DPAD_CENTER'
                        Start-Sleep -Milliseconds 1200
                        $uiSel = Get-UiDump ("selected-{0:D2}" -f $i)
                        $joinedSel = ((Get-UiTexts $uiSel) -join ' | ')
                        if ($joinedSel -match 'record \d+ of \d+ retained' -or $joinedSel -match 'Selected presentation') {
                            $selectionChanged = $true
                            $null = Save-Screenshot 'recent-media-selected'
                            $dpadLog.Add("selected row at scroll $i focus='$fl2'")
                        }
                    }
                }
            }
            Send-Key 'KEYCODE_DPAD_DOWN'
            Start-Sleep -Milliseconds 220
        }
        $p4.PhotoRows = $seenPhoto; $p4.VideoRows = $seenVideo; $p4.RecentRows = $seenRecent
        $p4.Thumbnails = $seenThumb; $p4.SelectionChanged = $selectionChanged
        $p4.DpadNav = ($rotationOpened -or $selectionChanged -or $dpadLog.Count -gt 2)
        Write-Log ("Phase 4: Media rotation views: photo={0} video={1} recent={2} thumbnails={3} selection-changed={4}" -f $seenPhoto, $seenVideo, $seenRecent, $seenThumb, $selectionChanged) 'White'
    } else {
        $p4.MediaRotationOpened = $false
        $null = Save-Screenshot 'media-rotation-not-opened'
        Write-Log "Phase 4: Media rotation button was not reached by the automated D-pad sequence; see ui/nav-*.xml and screenshots." 'Yellow'
    }
    $p4.Notes = @(($dpadLog -join ' ; '))
    Send-Key 'KEYCODE_BACK'; Start-Sleep -Milliseconds 500; Send-Key 'KEYCODE_HOME'; Start-Sleep -Seconds 1
    $null = Save-Screenshot 'after-phase4-home'
    $retrievalScript = Join-Path $PSScriptRoot 'Get-ScreenSaverDiagnostics.ps1'
    if (Test-Path -LiteralPath $retrievalScript) {
        Write-Log "Phase 4: running sanitized diagnostic retrieval script (read-only)" 'Cyan'
        $retrOut = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $retrievalScript -Tv $Tv -OutputDirectory $OutputDirectory 2>&1 | Out-String
        $p4.RetrievalScriptOk = ($LASTEXITCODE -eq 0)
        [System.IO.File]::WriteAllText((Join-Path $OutputDirectory 'retrieval-script-output.txt'), $retrOut, (New-Object System.Text.UTF8Encoding($false)))
        $latest = Get-ChildItem -LiteralPath $OutputDirectory -Filter 'screensaver-diagnostics-*.txt' -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if ($latest) { $p4.RetrievalReport = $latest.Name }
        Write-Log ("Phase 4: retrieval script exitOk={0}; report={1}" -f $p4.RetrievalScriptOk, $p4.RetrievalReport) 'White'
    } else {
        $p4.RetrievalScriptOk = $false
        Write-Log "Phase 4: retrieval script not found: $retrievalScript" 'Red'
    }
}
# ---- Consolidated acceptance evaluation and report ------------------------------
$manualVolChangeSeen = $false
try {
    $volLog = (Invoke-Adb @('logcat', '-d', '-s', 'ScreenSaverVolume')).Output
    if ($volLog -match 'Manual volume change observed') { $manualVolChangeSeen = $true }
} catch { }
$initialVolEvidenceOk = $initialVolumeOk
$initialVolSource = 'baseline audio snapshot'
if (-not $initialVolumeOk -and $prepareEvidence -and $prepareEvidence.Original -gt $MaxStartupVolume -and -not $prepareEvidence.Muted) {
    $initialVolEvidenceOk = $true; $initialVolSource = 'startup Prepare log (baseline snapshot was after startup began)'
}
$results = New-Object System.Collections.Generic.List[object]
function Add-Result { param([string]$Phase, [string]$Criterion, [string]$Status, [string]$Evidence)
    $results.Add([pscustomobject]@{ Phase = $Phase; Criterion = $Criterion; Status = $Status; Evidence = $Evidence }) }
Add-Result '1 Baseline' 'Installed version and candidate identity' $(if ($identityOk) { 'PASS' } else { 'FAIL' }) ("versionCode={0} versionName={1}; installed APK SHA-256 {2}; expected {3}" -f $verCode, $verName, $apkHash, $ExpectedSha256)
Add-Result '1 Baseline' 'Configured Android screensaver inactivity timeout (owner expects 5 minutes)' $(if ($timeoutOk) { 'PASS' } else { 'FAIL - mismatch reported, not changed' }) ("screen_off_timeout={0} s; dreamsEnabled={1}; activateOnSleep={2}; screensaver_enabled={3}; component={4}" -f $powerBase.TimeoutSeconds, $powerBase['mDreamsEnabledSetting'], $powerBase['mDreamsActivateOnSleepSetting'], $powerBase['screensaver_enabled'], $powerBase['screensaver_components'])
Add-Result '1 Baseline' 'Baseline captured (settings, audio, rotation counters, diagnostics, memory)' 'PASS' ("settings sanitized; audio muted={0} vol={1}; video cycle={2} seen={3}; stats keys={4}; NDJSON entries={5}; startup sessions={6}; pid={7} PSS={8} KB" -f $audioBase.Muted, $audioBase.Volume, $videoBase.Cycle, $videoBase.Seen, $statsBase.Count, $entriesBase.Count, $startupBase.Count, $memBase.Pid, $memBase.TotalKb)
Add-Result '1 Baseline' 'Initial volume and mute state captured' 'PASS' ("baseline muted={0} volume={1}; final startup Prepare original={2} muted={3}" -f $audioBase.Muted, $audioBase.Volume, $(if ($prepareEvidence) { $prepareEvidence.Original } else { 'n/a' }), $(if ($prepareEvidence) { $prepareEvidence.Muted } else { 'n/a' }))
Add-Result '1 Baseline' 'Live Immich readiness (read-only, no playback started)' $(if ($ready['Immich container healthy (Pi)']) { 'PASS' } else { 'UNVERIFIED' }) ("Pi docker: {0}" -f $ready['Pi docker detail'])
Add-Result '1 Baseline' 'Live VideoPrep readiness (read-only, no playback started)' $(if ($ready['VideoPrep container healthy (Pi)']) { 'PASS' } else { 'UNVERIFIED' }) ("Pi docker: {0}" -f $ready['Pi docker detail'])
$spotifyReadyOk = ($ready['Spotify app package']) -and ($ready['Spotify API reachable']) -and ($ready['Spotify configured enabled']) -and ($ready['Spotify playlist selected']) -and ($ready['Spotify account paired'])
Add-Result '1 Baseline' 'Live Spotify readiness without initiating playback' $(if ($spotifyReadyOk) { 'PASS' } else { 'UNVERIFIED' }) ("appPackage={0}; apiReachable={1}; enabled={2}; playlistSelected={3}; accountPaired={4}; no playback command was sent" -f $ready['Spotify app package'], $ready['Spotify API reachable'], $ready['Spotify configured enabled'], $ready['Spotify playlist selected'], $ready['Spotify account paired'])
Add-Result '2 Startup' 'Three natural startups after five-minute idle intervals' $(if ($startupCycles.Count -eq 3) { 'PASS' } else { 'FAIL' }) ("qualified cycles={0}; final idle={1:N1}s; no dream launch was issued" -f $startupCycles.Count, $idleElapsed)
Add-Result '2 Startup' "Startup volume settles at <= $MaxStartupVolume before automatic audio playback" $(if ($volStartupOk) { 'PASS' } else { 'FAIL' }) ("outcome={0}; target={1}; settled(log)={2}; settled(history)={3}; original(log)={4}; gateReleased={5}; settledBeforeGate={6}; max sampled volume before playback={7}" -f $volumeOutcome, $volumeTarget, $(if ($settledEvidence) { $settledEvidence.Actual } else { 'n/a' }), $(if ($sessionStartup) { $sessionStartup.volumeSettled } else { 'n/a' }), $volumeOriginal, $gateReleased, $settledBeforeGate, $prePlayMaxVol)
Add-Result '2 Startup' 'Startup volume overlay appears, updates and dismisses when reducing' $(if ($startupCycles.Count -eq 3 -and @($startupCycles | Where-Object { $_.StartingVolume -gt $MaxStartupVolume -and (-not $_.OverlayShown -or -not $_.OverlayDismissed) }).Count -eq 0) { 'PASS' } else { 'FAIL' }) ("final cycle shown={0} updates={1} dismissed={2} screenshot={3}" -f $overlayShown, $overlayUpdates, $overlayDismissed, $overlayScreenshot)
Add-Result '2 Startup' 'Spotify starts automatically without account switching or manual intervention' $(if ($spotifyAutostartOk -and -not $accountSwitchSeen) { 'PASS' } else { 'FAIL' }) ("history session: trigger='{0}' autostart={1} initial={2} observed={3} recovery={4} attempts={5}; accountSwitchLogSeen={6}" -f $sessionTrigger, $sessionAutostart, $sessionInitial, $sessionObserved, $sessionRecovery, $sessionStartAttempts, $accountSwitchSeen)
Add-Result '2 Startup' 'Photos begin displaying normally' $(if ($firstPhotoAtMs -gt 0 -and $firstPhotoElapsed -ge 0 -and $firstPhotoElapsed -le 60 -and $qualPhotoCounted -gt 0) { 'PASS' } else { 'FAIL' }) ("first photo presentation at +{0:N1} s; observed qualification photo presentations={1} (counted {2}); unique assets={3}" -f $firstPhotoElapsed, $qualPhotoAll, $qualPhotoCounted, $qualPhotoUniqueAll)
Add-Result '2 Startup' 'First actual video presentation within 60 seconds of startup' $(if ($firstVideoElapsed -gt 0 -and $firstVideoElapsed -le 60) { 'PASS' } elseif ($firstVideoElapsed -gt 60) { 'FAIL' } else { 'FAIL - no video presentation observed' }) ("first video at +{0:N1} s (source: {1}); video logcat rotation_presented={2}; selected={3}; deferred={4}; qualification video entries={5}" -f $firstVideoElapsed, $firstVideoSource, $videoLogCounts['rotation_presented'], $videoLogCounts['rotation_selected'], $videoLogCounts['rotation_deferred'], $qualVideoAll)
$diagRecordOk = ($null -ne $sessionStartup) -and ($sessionBuild -eq $ExpectedVersionCode) -and ($qualificationEvents.Count -gt 0) -and $statsCompleteFlag
Add-Result '2 Startup' 'Startup and recent-media diagnostics accurately record observed events' $(if ($diagRecordOk) { 'PASS' } else { 'FAIL' }) ("startup history session build={0} initial={1} observed={2} endedSaved={3}; qualification entries observed={4}; stats p={5} ok={6}; invariant(p=pc+vc+nc)={7}; counter reconciliation={8}" -f $sessionBuild, $sessionInitial, $sessionObserved, $(if ($sessionStartup) { $sessionStartup.endedAt } else { 'n/a' }), $qualificationEvents.Count, $statsPNow, $statsCompleteFlag, $statsInvariantOk, $counterReconciles)
Add-Result '3 Monitor' 'Two-hour continuous monitoring following startup acceptance (passive, ~30 s samples)' $(if ($monitoringCompleteOk) { 'PASS' } else { 'FAIL' }) ("samples={0}; monitored duration={1:N1} min; dream ended early={2}; adb/sample errors={3}; qualification completed {4} s after startup" -f $samples.Count, $coverageMinutes, $dreamEndedEarly, $adbErrors, $qualificationDelay)
Add-Result '3 Monitor' 'Photo presentations, unique photos, repeat classification and offline/cross-cycle repeats' $(if ($photoAll -gt 0) { 'PASS' } else { 'FAIL' }) ("observed photo presentations={0}; counted={1}; unique assets (all)={2}; unique counted={3}; companion={4}; new-in-cycle(observed/stat delta)={5}/{6}; cross-cycle={7}/{8} ({9}); same-cycle automatic={10}/{11} ({12}); same-cycle offline={13}/{14} ({15}); unknown={16}/{17}; offline mode displays={18}" -f $photoAll, $photoCounted, $photoUniqueAll, $photoUniqueCounted, $photoCompanion, $photoNew, $deltaPn, $photoCross, $deltaPx, (Get-PercentText $deltaPx $deltaPc), $photoSameAuto, $deltaPa, (Get-PercentText $deltaPa $deltaPc), $photoSameOff, $deltaPo, (Get-PercentText $deltaPo $deltaPc), $photoUnknown, $deltaPu, $deltaPf)
$sameCyclePhotoStatus = if ($photoAll -le 0) { 'FAIL' } elseif ($deltaPa -gt 0 -or $photoSameAuto -gt 0) { 'REVIEW' } else { 'PASS' }
Add-Result '3 Monitor' 'Unexpected same-cycle photo repeats' $sameCyclePhotoStatus ("automatic same-cycle repeats: stat delta={0}, observed entries={1}; percentage={2}; exact asset IDs only (no visual-similarity claim)" -f $deltaPa, $photoSameAuto, (Get-PercentText $deltaPa $deltaPc))
Add-Result '3 Monitor' 'Video presentations, unique assets, same-cycle/cross-cycle asset repeats' $(if ($videoCounted -gt 0) { 'PASS' } else { 'FAIL' }) ("observed video presentations={0}; counted={1}; unique counted assets={2}; new-asset-in-cycle={3}/{4}; cross-cycle asset repeat={5}/{6} ({7}); same-cycle asset repeat={8}/{9} ({10}); unknown asset class={11}/{12}; rotation_presented={13} (fallback {14})" -f $videoAll, $videoCounted, $videoUniqueAssets, $videoNewAsset, $deltaVn, $videoCrossAsset, $deltaVx, (Get-PercentText $deltaVx $deltaVc), $videoSameAsset, $deltaVa, (Get-PercentText $deltaVa $deltaVc), $videoUnknownAsset, $deltaVu, $videoLogCounts['rotation_presented'], $videoLogCounts['rotation_presented_fallback'])
$sameCycleVideoStatus = if ($videoCounted -le 0) { 'FAIL' } elseif ($deltaVa -gt 0 -or $videoSameAsset -gt 0) { 'REVIEW' } else { 'PASS' }
Add-Result '3 Monitor' 'Unexpected same-cycle video repeats' $sameCycleVideoStatus ("same-cycle asset repeats: stat delta={0}, observed entries={1}; percentage={2}" -f $deltaVa, $videoSameAsset, (Get-PercentText $deltaVa $deltaVc))
$footageStatus = if ($videoCounted -le 0) { 'FAIL' } elseif ($videoUnmeasured -gt 0) { 'REVIEW' } else { 'PASS' }
Add-Result '3 Monitor' 'Previously displayed videos, footage overlap and previously unseen footage' $footageStatus ("previously displayed video assets (rotation recent retained at monitoring baseline/end)={0}/{1}; footage observed/stat-delta: first={2}/{3} new-footage={4}/{5} partial-overlap={6}/{7} repeated={8}/{9} unmeasured={10}/{11}; total measured overlap={12:N1} s; baseline cycle={13} seen={14} -> final cycle={15} seen={16}" -f $videoMonitorBase.Recent, $videoFinal.Recent, $videoFirstFootage, $deltaV1, $videoNewFootage, $deltaV2, $videoPartialOverlap, $deltaV3, $videoRepeatedFootage, $deltaV4, $videoUnmeasured, $deltaV5, ($videoOverlapMsSum / 1000.0), $videoMonitorBase.Cycle, $videoMonitorBase.Seen, $videoFinal.Cycle, $videoFinal.Seen)
Add-Result '3 Monitor' 'Deferred and quarantined videos' 'PASS' ("deferred active/stored baseline={0}/{1} final={2}/{3}; quarantine active/stored baseline={4}/{5} final={6}/{7}; logcat rotation_deferred={8} video_incompatible={9} rotation_service_unavailable={10} preparation_failed={11}; opportunities baseline played/deferred/failed={12}/{13}/{14} final={15}/{16}/{17} pending={18}" -f $videoMonitorBase.DeferredActive, $videoMonitorBase.DeferredStored, $videoFinal.DeferredActive, $videoFinal.DeferredStored, $videoMonitorBase.QuarantineActive, $videoMonitorBase.QuarantineStored, $videoFinal.QuarantineActive, $videoFinal.QuarantineStored, $videoLogCounts['rotation_deferred'], $videoLogCounts['video_incompatible'], $videoLogCounts['rotation_service_unavailable'], $videoLogCounts['preparation_failed'], $videoMonitorBase.OpportunitiesPlayed, $videoMonitorBase.OpportunitiesDeferred, $videoMonitorBase.OpportunitiesFailed, $videoFinal.OpportunitiesPlayed, $videoFinal.OpportunitiesDeferred, $videoFinal.OpportunitiesFailed, $videoFinal.OpportunityPending)
Add-Result '3 Monitor' 'Spotify playback state and interruptions' $(if ($playbackPlayingSamples -gt 0 -and $spotifyInterruptionsOk) { 'PASS' } elseif ($playbackPlayingSamples -le 0) { 'FAIL' } else { 'REVIEW' }) ("samples playing={0} paused={1} other={2}; playing->non-playing transitions={3}; transitions back to playing={4}; final sample state='{5}'; history recovery result='{6}' recoveryAttempts={7}; spotify log operations={8}" -f $playbackPlayingSamples, $playbackPausedSamples, $playbackOtherSamples, $playbackInterruptions, $playbackRecoveries, $lastPlaybackState, $sessionRecovery, $sessionRecoveryAttempts, (($spotifyLogCounts.Keys | Sort-Object | ForEach-Object { "$_=$($spotifyLogCounts[$_])" }) -join ' '))
$sessionVolStatus = if ($volStartupOk -and $allPostStartupVolsOk -and -not $manualVolChangeSeen) { 'PASS' } elseif ($manualVolChangeSeen) { 'UNVERIFIED - manual volume change observed' } else { 'FAIL' }
Add-Result '3 Monitor' 'Startup volume compliance throughout playback session' $sessionVolStatus ("settled={0}; max volume whole session={1}; samples after +15 s above {2}: {3}; manual volume change observed in log={4}" -f $settledVolume, $maxVolumePostStartup, $MaxStartupVolume, $lateVolSamples.Count, $manualVolChangeSeen)
Add-Result '3 Monitor' 'Application crashes, restarts/stalls and infrastructure failures' $(if ($crashEvents.Count -eq 0 -and $pidChanges.Count -eq 0) { 'PASS' } else { 'FAIL' }) ("crash-buffer entries for package={0}; pid changes={1}; dominant pid={2}; adb/sample errors={3}; video preparation failures={4}; service-unavailable events={5}" -f $crashEvents.Count, $pidChanges.Count, $dominantPid, $adbErrors, $videoLogCounts['preparation_failed'], $videoLogCounts['rotation_service_unavailable'])
Add-Result '3 Monitor' 'Application memory usage and sustained growth' $(if ($memOk) { 'PASS' } else { 'FAIL' }) ("samples={0}; first={1:N1} MB min={2:N1} MB max={3:N1} MB final={4:N1} MB; growth over min={5:N1} MB; slope={6:N2} MB/min; longest rising run={7} (heuristic PASS: no crash/PID change, growth <60 MB, slope <2 MB/min, rising run <=12)" -f $memSamples.Count, ($memFirst / 1024.0), ($memMin / 1024.0), ($memMax / 1024.0), ($memFinal / 1024.0), ($memGrowthKb / 1024.0), $memSlopeMbMin, $maxUpRun)
$consistencyOk = $statsCompleteFlag -and $statsInvariantOk -and $counterReconciles -and $photoCounterReconciles -and $videoCounterReconciles -and ($seqGaps -eq 0) -and ($statsLs -ge $maxSeq)
Add-Result '3 Monitor' 'Diagnostic history and cumulative counter consistency' $(if ($consistencyOk) { 'PASS' } else { 'FAIL' }) ("stats ok={0}; p={1}=pc({2})+vc({3})+nc({4}) -> {5}; delta p={6} vs observed monitoring-window events (qualification events excluded={7}) -> expected {8} reconciles={9}; photo reconciles={10}; video reconciles={11}; sequence gaps={12}; stats lastSeq={13} >= max observed seq={14}; monitoring baseline seq={15}; NDJSON history is bounded (500 entries) so persistent counters are authoritative" -f $statsCompleteFlag, $statsPNow, $statsPcNow, $statsVcNow, $statsNcNow, $statsInvariantOk, $deltaP, $excludedQualificationEvents, $expectedDelta, $counterReconciles, $photoCounterReconciles, $videoCounterReconciles, $seqGaps, $statsLs, $maxSeq, $monitorBaselineSeq)
if ($p4.Executed) {
    Add-Result '4 Completion' 'System Health diagnostic views open with version label' $(if ($p4.HealthOpened -and $p4.HealthVersionShown) { 'PASS' } else { 'FAIL/UNVERIFIED' }) ("opened={0}; version label 2.10.2-r6-r12 shown={1}; ui/health.xml; screenshots/health-overview.png" -f $p4.HealthOpened, $p4.HealthVersionShown)
    Add-Result '4 Completion' 'Media rotation photo and video diagnostic rows' $(if ($p4.MediaRotationOpened -and $p4.PhotoRows -and $p4.VideoRows) { 'PASS' } else { 'FAIL/UNVERIFIED' }) ("opened via D-pad={0}; photo rows seen={1}; video rows seen={2}; screenshots media-rotation-*.png and ui/scroll-*.xml" -f $p4.MediaRotationOpened, $p4.PhotoRows, $p4.VideoRows)
    Add-Result '4 Completion' 'Recent-media history and thumbnail rendering' $(if ($p4.RecentRows -and $p4.Thumbnails) { 'PASS' } elseif ($p4.RecentRows) { 'REVIEW - recent rows shown but cached photo thumbnail content not detected in UI dump' } else { 'FAIL/UNVERIFIED' }) ("recent history rows seen={0}; cached photo thumbnail label seen in UI hierarchy={1}; screenshots/recent-media-*.png" -f $p4.RecentRows, $p4.Thumbnails)
    Add-Result '4 Completion' 'D-pad navigation and recent item selection' $(if ($p4.DpadNav -and $p4.SelectionChanged) { 'PASS' } elseif ($p4.DpadNav) { 'REVIEW - navigation observed, selection change not confirmed' } else { 'FAIL/UNVERIFIED' }) ("navigation log: {0}" -f @($p4.Notes)[0])
    Add-Result '4 Completion' 'Exit screensaver and volume restoration behaviour' $(if ($p4.DreamExitOk -eq $true -and $p4.RestoreOk -eq $true) { 'PASS' } elseif ($p4.RestoreOk -eq $false) { 'FAIL' } else { 'REVIEW/UNVERIFIED' }) ($p4.RestoreDetail)
    Add-Result '4 Completion' 'Existing sanitized diagnostic retrieval script executed' $(if ($p4.RetrievalScriptOk) { 'PASS' } else { 'FAIL' }) ("exit ok={0}; diagnostic report file={1}; output saved to retrieval-script-output.txt" -f $p4.RetrievalScriptOk, $p4.RetrievalReport)
} else {
    Add-Result '4 Completion' 'Phase 4 device checks (System Health, D-pad, exit/restore, retrieval)' 'UNVERIFIED' 'skipped by -NoPhase4'
}
$failCount = @($results | Where-Object { $_.Status -like 'FAIL*' }).Count
$reviewCount = @($results | Where-Object { $_.Status -like 'REVIEW*' -or $_.Status -like 'UNVERIFIED*' }).Count
$passCount = @($results | Where-Object { $_.Status -eq 'PASS' }).Count
$overall = if ($failCount -eq 0) { 'PASS' } else { 'FAIL' }
# ---- Build consolidated report ---------------------------------------------------
$report = New-Object System.Collections.Generic.List[string]
function Add-Report { param([string]$Line = '') $report.Add($Line) }
function Clear-Field { param([string]$Text) return (([string]$Text) -replace '\|', '/') -replace '\s+', ' ' }
$generatedAt = Get-Date -Format 'yyyy-MM-dd HH:mm:ss zzz'
Add-Report '# ScreenSaver R6-R12 (53) - Automated Sony Bravia Physical Acceptance Report'
Add-Report ''
Add-Report ("- Generated: {0} by {1} {2}" -f $generatedAt, $scriptName, $scriptVersion)
Add-Report ("- Device: Sony Bravia at {0}; Android {1}" -f $Tv, '10 (SDK 29)')
Add-Report ("- Installed package: {0} versionCode={1} versionName={2}; firstInstallTime={3}; lastUpdateTime={4}" -f $pkg, $verCode, $verName, $firstInstall, $lastUpdate)
Add-Report ("- Installed APK SHA-256: {0} (expected {1}) identity={2}" -f $apkHash, $ExpectedSha256, $identityOk)
Add-Report ("- Report folder: {0}" -f $OutputDirectory)
Add-Report ''
Add-Report '## Verdict'
Add-Report ''
Add-Report ("**Overall automated result: {0}** - {1} PASS, {2} FAIL, {3} REVIEW/UNVERIFIED." -f $overall, $passCount, $failCount, $reviewCount)
Add-Report 'Automated passive-observation acceptance. REVIEW/UNVERIFIED items and the human-observation list below require owner confirmation. No visual-similarity or audible-output claim is made.'
Add-Report ''
Add-Report '## Acceptance criteria results'
Add-Report ''
Add-Report '| Phase | Criterion | Result | Evidence |'
Add-Report '|---|---|---|---|'
foreach ($r in $results) {
    Add-Report ("| {0} | {1} | {2} | {3} |" -f $r.Phase, $r.Criterion, $r.Status, (Clear-Field $r.Evidence))
}
Add-Report ''
Add-Report '## Phase 1 - Baseline'
Add-Report ''
Add-Report ("- Identity: versionCode={0}, versionName={1}, installed APK matches candidate={2}; package path={3}" -f $verCode, $verName, $identityOk, $pmPath)
Add-Report ("- Inactivity timeout: screen_off_timeout={0} s; dreamsEnabled={1}; dreamsActivateOnSleep={2}; screensaver_enabled={3}; screensaver_components={4}; expected {5} s; result={6}" -f $powerBase.TimeoutSeconds, $powerBase['mDreamsEnabledSetting'], $powerBase['mDreamsActivateOnSleepSetting'], $powerBase['screensaver_enabled'], $powerBase['screensaver_components'], $IdleTimeoutSeconds, $(if ($timeoutOk) { 'OK' } else { 'MISMATCH (reported, not changed)' }))
Add-Report ("- Settings (sanitized): {0}" -f (Format-SettingsSummary $settingsBase))
Add-Report ("- Audio baseline: STREAM_MUSIC muted={0} volume={1} devices={2}; unmuted volume > {3}: {4} (source: {5})" -f $audioBase.Muted, $audioBase.Volume, $audioBase.Devices, $MaxStartupVolume, $initialVolEvidenceOk, $initialVolSource)
Add-Report ("- Video rotation baseline: cycle={0}, seen={1}, recent retained={2}, deferred active/stored={3}/{4}, quarantine active/stored={5}/{6}, footage assets={7} intervals={8} coveredMs={9}, opportunities played/deferred/failed={10}/{11}/{12} pending={13}" -f $videoBase.Cycle, $videoBase.Seen, $videoBase.Recent, $videoBase.DeferredActive, $videoBase.DeferredStored, $videoBase.QuarantineActive, $videoBase.QuarantineStored, $videoBase.FootageAssets, $videoBase.FootageIntervals, $videoBase.FootageMs, $videoBase.OpportunitiesPlayed, $videoBase.OpportunitiesDeferred, $videoBase.OpportunitiesFailed, $videoBase.OpportunityPending)
Add-Report ("- Diagnostics baseline: cumulative stats keys={0} (preexisting p={1}); NDJSON entries retained={2}; startup history sessions={3}; on-device export present={4} first line='{5}'" -f $statsBase.Count, (Get-StatVal $statsBase 'p'), $entriesBase.Count, $startupBase.Count, ([bool]$exportBaseText), $exportStamp)
Add-Report ("- Memory baseline: pid={0}, TOTAL PSS={1} KB, Java Heap={2} KB, Native Heap={3} KB" -f $memBase.Pid, $memBase.TotalKb, $memBase.JavaKb, $memBase.NativeKb)
Add-Report ("- Readiness (read-only; no Spotify playback initiated): Spotify app={0}, Spotify API reachable={1}, Spotify enabled={2}, playlist selected={3}, account paired={4}; Pi docker: {5}" -f $ready['Spotify app package'], $ready['Spotify API reachable'], $ready['Spotify configured enabled'], $ready['Spotify playlist selected'], $ready['Spotify account paired'], $ready['Pi docker detail'])
Add-Report ''
Add-Report '## Phase 2 - Natural automatic startup'
foreach ($c in $startupCycles) {
    Add-Report ("- Qualification {0}/3: idle={1:N1}s; volume {2} to {3} ({4}); Spotify={5}; photo=true; video=true; overlay shown={6}, dismissed={7}, screenshot={8}" -f $c.Cycle, $c.IdleSeconds, $c.StartingVolume, $c.FinalVolume, $c.VolumeOutcome, $c.Spotify, $c.OverlayShown, $c.OverlayDismissed, $c.OverlayScreenshot)
}
Add-Report ''
if ($startupDetected) {
    Add-Report ("- Final automatic startup observed: ScreenSaverDiscovery dream startup at {0} (device epoch {1:N3}); monitoring attached {2} s after startup; HOME reset the idle timer beforehand." -f [DateTimeOffset]::FromUnixTimeMilliseconds($startupAtMs).ToLocalTime().ToString('yyyy-MM-dd HH:mm:ss'), $startup.Epoch, $attachDelay)
} else {
    Add-Report '- Automatic startup was NOT observed within the wait window; no manual launch/input was issued.'
}
Add-Report ("- Startup volume: original(log)={0} muted={1}; configuredMax={2} target={3}; settled(log)={4} steps={5} durationMs={6} receiverOverride={7}; history outcome='{8}' settled={9} gateReleased={10}; PlaybackGate log='{11}'; settled-before-gate={12}; max sampled volume before playback={13}" -f $(if ($prepareEvidence) { $prepareEvidence.Original } else { 'n/a' }), $(if ($prepareEvidence) { $prepareEvidence.Muted } else { 'n/a' }), $MaxStartupVolume, $volumeTarget, $(if ($settledEvidence) { $settledEvidence.Actual } else { 'n/a' }), $(if ($settledEvidence) { $settledEvidence.Steps } else { 'n/a' }), $(if ($settledEvidence) { $settledEvidence.DurationMs } else { 'n/a' }), $(if ($settledEvidence) { $settledEvidence.ReceiverOverride } else { 'n/a' }), $volumeOutcome, $settledVolume, $gateReleased, $(if ($gateEvidence) { $gateEvidence.Text } else { 'not captured' }), $settledBeforeGate, $prePlayMaxVol)
Add-Report ("- Spotify automatic startup (startup history): build={0}; trigger='{1}'; autostart={2}; initialResult='{3}' phase='{4}' issue='{5}'; initialPlayRequestSent={6}; observedPlayback='{7}'; recoveryResult='{8}'; startAttempts={9}; verificationReads={10}; recoveryAttempts={11}; account switch log seen={12}" -f $sessionBuild, $sessionTrigger, $sessionAutostart, $sessionInitial, $(if ($sessionStartup) { $sessionStartup.initialPhase } else { '' }), $(if ($sessionStartup) { $sessionStartup.initialIssue } else { '' }), $(if ($sessionStartup) { $sessionStartup.initialPlayRequestSent } else { '' }), $sessionObserved, $sessionRecovery, $sessionStartAttempts, $(if ($sessionStartup) { $sessionStartup.verificationReads } else { '' }), $sessionRecoveryAttempts, $accountSwitchSeen)
Add-Report ("- Photos: first recent-media photo entry at +{0:N1} s after startup; observed qualification photo presentations={1}, counted={2}, unique assets={3}; companion displays={4}" -f $firstPhotoElapsed, $qualPhotoAll, $qualPhotoCounted, $qualPhotoUniqueAll, $qualPhotoCompanion)
Add-Report ("- First actual video presentation: +{0:N1} s after startup (source: {1}); logcat rotation_presented={2}, fallback={3}; rotation_selected={4}; rotation_deferred={5}; qualification video entries counted={6}; footage unmeasured={7}" -f $firstVideoElapsed, $firstVideoSource, $videoLogCounts['rotation_presented'], $videoLogCounts['rotation_presented_fallback'], $videoLogCounts['rotation_selected'], $videoLogCounts['rotation_deferred'], $qualVideoCounted, $qualVideoUnmeasured)
Add-Report ("- Recent-media and startup diagnostics: monitoring-window observed events={0} (qualification events excluded={1}); cumulative stats final p={2} pc={3} vc={4} nc={5}; stats ok={6}; p=pc+vc+nc invariant={7}; startup history sessions final={8}" -f $monitorEvents.Count, $excludedQualificationEvents, $statsPNow, $statsPcNow, $statsVcNow, $statsNcNow, $statsCompleteFlag, $statsInvariantOk, $sessionsFinal.Count)
Add-Report ''
Add-Report '## Phase 3 - Two-hour continuous monitoring'
Add-Report ''
$firstSampleEl = 0; if ($samples.Count -gt 0) { $firstSampleEl = [double]$samples[0].ElapsedSec }
Add-Report ("- Coverage: samples={0}; first sample at +{1:N1} s after startup; monitored duration={2:N1} min after qualification; sample cadence target ~{3} s; dream ended early={4}; ADB/sample errors={5}; monitoring baseline seq={6}; baseline device ms={7}; qualification events excluded={8}" -f $samples.Count, $firstSampleEl, $coverageMinutes, $SampleSeconds, $dreamEndedEarly, $adbErrors, $monitorBaselineSeq, $monitorBaselineMs, $excludedQualificationEvents)
Add-Report ''
Add-Report '### Photo rotation (observed presentation events + persistent cumulative counters)'
Add-Report ''
Add-Report ("- Observed in this session: total photo presentations={0}; counted={1}; not counted={2}; unique assets (all)={3}; unique counted assets={4}; companion displays={5}" -f $photoAll, $photoCounted, ($photoAll - $photoCounted), $photoUniqueAll, $photoUniqueCounted, $photoCompanion)
Add-Report ("- Cumulative counter deltas: presentations p={0}; photo counted pc={1}; photo not counted pnc={2}; new-in-cycle pn={3}; cross-cycle px={4} ({5}); same-cycle automatic pa={6} ({7}); same-cycle offline po={8} ({9}); unknown pu={10}; companion pk={11}; manual pm={12}; offline counted pf={13}; history-replay not counted pr={14}" -f $deltaP, $deltaPc, $deltaPnc, $deltaPn, $deltaPx, (Get-PercentText $deltaPx $deltaPc), $deltaPa, (Get-PercentText $deltaPa $deltaPc), $deltaPo, (Get-PercentText $deltaPo $deltaPc), $deltaPu, $deltaPk, $deltaPm, $deltaPf, ((Get-StatVal $statsFinal 'pr') - (Get-StatVal $statsMonitorBase 'pr')))
Add-Report ("- Observed-entry classification: new={0}; cross-cycle={1}; same-cycle automatic={2}; same-cycle offline={3}; unknown/not-applicable={4}; offline mode displays={5}" -f $photoNew, $photoCross, $photoSameAuto, $photoSameOff, $photoUnknown, $photoOffline)
Add-Report '- Repeat percentages use counted photo presentations (R6-R11 cumulative counters) as the denominator; zero counted presentations yields Unavailable.'
Add-Report ''
Add-Report '### Video rotation (observed events + persistent rotation state)'
Add-Report ''
Add-Report ("- Observed video presentations: total={0}; counted={1}; unique counted assets={2}; fallback presentations={3}; unmeasured footage={4}" -f $videoAll, $videoCounted, $videoUniqueAssets, $videoFallbackCount, $videoUnmeasured)
Add-Report ("- Cumulative counter deltas: video counted vc={0}; new asset in cycle vn={1}; cross-cycle asset repeat vx={2} ({3}); same-cycle asset repeat va={4} ({5}); unknown asset class vu={6}; forced/test/history not counted delta={7}" -f $deltaVc, $deltaVn, $deltaVx, (Get-PercentText $deltaVx $deltaVc), $deltaVa, (Get-PercentText $deltaVa $deltaVc), $deltaVu, (((Get-StatVal $statsFinal 'vf') + (Get-StatVal $statsFinal 'vt') + (Get-StatVal $statsFinal 'vr')) - ((Get-StatVal $statsMonitorBase 'vf') + (Get-StatVal $statsMonitorBase 'vt') + (Get-StatVal $statsMonitorBase 'vr'))))
Add-Report ("- Footage counter deltas: first footage v1={0}; previously unseen footage of a shown video v2={1}; partial overlap v3={2}; repeated footage same range v4={3}; unmeasured v5={4}; sum of measured overlap in session entries={5:N1} s" -f $deltaV1, $deltaV2, $deltaV3, $deltaV4, $deltaV5, ($videoOverlapMsSum / 1000.0))
Add-Report ("- Observed-entry classification: new-asset={0}; cross-cycle asset repeat={1}; same-cycle asset repeat={2}; unknown/not-applicable={3}; footage first={4}; new footage={5}; partial overlap={6}; repeated={7}; unmeasured={8}" -f $videoNewAsset, $videoCrossAsset, $videoSameAsset, $videoUnknownAsset, $videoFirstFootage, $videoNewFootage, $videoPartialOverlap, $videoRepeatedFootage, $videoUnmeasured)
Add-Report ("- Rotation state monitoring baseline -> final: cycle {0} -> {1}; persisted seen {2} -> {3}; recent retained {4} -> {5}; footage assets {6} -> {7}; footage intervals {8} -> {9}; coveredMs {10} -> {11}; deferred active/stored {12}/{13} -> {14}/{15}; quarantine active/stored {16}/{17} -> {18}/{19}; opportunities played/deferred/failed {20}/{21}/{22} -> {23}/{24}/{25} pending={26}" -f $videoMonitorBase.Cycle, $videoFinal.Cycle, $videoMonitorBase.Seen, $videoFinal.Seen, $videoMonitorBase.Recent, $videoFinal.Recent, $videoMonitorBase.FootageAssets, $videoFinal.FootageAssets, $videoMonitorBase.FootageIntervals, $videoFinal.FootageIntervals, $videoMonitorBase.FootageMs, $videoFinal.FootageMs, $videoMonitorBase.DeferredActive, $videoMonitorBase.DeferredStored, $videoFinal.DeferredActive, $videoFinal.DeferredStored, $videoMonitorBase.QuarantineActive, $videoMonitorBase.QuarantineStored, $videoFinal.QuarantineActive, $videoFinal.QuarantineStored, $videoMonitorBase.OpportunitiesPlayed, $videoMonitorBase.OpportunitiesDeferred, $videoMonitorBase.OpportunitiesFailed, $videoFinal.OpportunitiesPlayed, $videoFinal.OpportunitiesDeferred, $videoFinal.OpportunitiesFailed, $videoFinal.OpportunityPending)
Add-Report ("- Logcat video evidence: rotation_selected={0}; rotation_presented={1}; presented-fallback={2}; rotation_deferred={3}; video_incompatible={4}; rotation_service_unavailable={5}; preparation_failed={6}; failed prep_response={7}; recovery_probe={8}" -f $videoLogCounts['rotation_selected'], $videoLogCounts['rotation_presented'], $videoLogCounts['rotation_presented_fallback'], $videoLogCounts['rotation_deferred'], $videoLogCounts['video_incompatible'], $videoLogCounts['rotation_service_unavailable'], $videoLogCounts['preparation_failed'], $videoLogCounts['prep_response_failed'], $videoLogCounts['recovery_probe'])
Add-Report ''
Add-Report '### Spotify, startup volume, memory and stability'
Add-Report ''
Add-Report ("- Spotify state samples: playing={0}; paused={1}; other={2}; playing->non-playing transitions={3}; transitions back to playing={4}; final state='{5}'; history recoveryResult='{6}' recoveryAttempts={7}; operations={8}" -f $playbackPlayingSamples, $playbackPausedSamples, $playbackOtherSamples, $playbackInterruptions, $playbackRecoveries, $lastPlaybackState, $sessionRecovery, $sessionRecoveryAttempts, (($spotifyLogCounts.Keys | Sort-Object | ForEach-Object { "$_=$($spotifyLogCounts[$_])" }) -join ' '))
Add-Report ("- Startup volume through session: settled={0}; max sampled STREAM_MUSIC volume whole session={1}; post-startup samples after +15 s above {2}: {3}; manual volume change observed={4}; restore log lines captured={5}" -f $settledVolume, $maxVolumePostStartup, $MaxStartupVolume, $lateVolSamples.Count, $manualVolChangeSeen, $restoreLines.Count)
Add-Report ("- Application memory: samples={0}; first={1:N1} MB; min={2:N1} MB; max={3:N1} MB; final={4:N1} MB; growth over min={5:N1} MB; linear slope={6:N2} MB/min; longest rising run={7} samples; process changes={8}; crashes={9}" -f $memSamples.Count, ($memFirst / 1024.0), ($memMin / 1024.0), ($memMax / 1024.0), ($memFinal / 1024.0), ($memGrowthKb / 1024.0), $memSlopeMbMin, $maxUpRun, $pidChanges.Count, $crashEvents.Count)
Add-Report ("- Counter consistency: stats ok={0}; p={1}=pc({2})+vc({3})+nc({4}) invariant={5}; observed monitoring-window events={6} (qualification events excluded={7}); delta p={8} expected={9} reconciles={10}; photo reconciles={11}; video reconciles={12}; sequence gaps={13}; stats lastSeq={14} vs max observed seq={15}; monitoring baseline seq={16}" -f $statsCompleteFlag, $statsPNow, $statsPcNow, $statsVcNow, $statsNcNow, $statsInvariantOk, $monitorEvents.Count, $excludedQualificationEvents, $deltaP, $expectedDelta, $counterReconciles, $photoCounterReconciles, $videoCounterReconciles, $seqGaps, $statsLs, $maxSeq, $monitorBaselineSeq)
Add-Report ("- ADB/sample errors during monitoring={0}; logcat tag counts (ScreenSaverDiscovery/Volume/SpotifyR4/Video present in buffer)" -f $adbErrors)
Add-Report ''
Add-Report '## Phase 4 - Completion checks'
Add-Report ''
if ($p4.Executed) {
    Add-Report ("- Screensaver exit: dream end observed={0}; detail: {1}" -f $p4.DreamExitOk, (Clear-Field $p4.RestoreDetail))
    Add-Report ("- Volume restoration PASS={0}: session playback volume was limited at startup and restored after owned playback stopped (observed sequence and ScreenSaverVolume restore lines are in the detail above)." -f $p4.RestoreOk)
    Add-Report ("- System Health view: opened={0}; version label 2.10.2-r6-r12 present={1}; evidence ui/health.xml, screenshots/health-overview.png" -f $p4.HealthOpened, $p4.HealthVersionShown)
    Add-Report ("- Media rotation pane: opened via D-pad={0}; photo rows={1}; video rows={2}; recent-media rows={3}; thumbnail label detected={4}; D-pad selection changed={5}" -f $p4.MediaRotationOpened, $p4.PhotoRows, $p4.VideoRows, $p4.RecentRows, $p4.Thumbnails, $p4.SelectionChanged)
    Add-Report ("- D-pad navigation trace: {0}" -f (Clear-Field (@($p4.Notes)[0])))
    Add-Report ("- Sanitized diagnostic retrieval script: exitOk={0}; report={1}; retrieval-script-output.txt saved" -f $p4.RetrievalScriptOk, $p4.RetrievalReport)
} else {
    Add-Report '- Phase 4 device checks were skipped (-NoPhase4).'
}
Add-Report ''
Add-Report '## Anomalies and observations'
Add-Report ''
$anomalies = New-Object System.Collections.Generic.List[string]
if ($crashEvents.Count -gt 0) { foreach ($c in $crashEvents) { $anomalies.Add(("Crash-buffer entry for package: {0}" -f (Clear-Field $c.Text))) } }
foreach ($pc in $pidChanges) { $anomalies.Add(("Process change: {0}" -f $pc)) }
if ($dreamEndedEarly) { $anomalies.Add(("Screensaver ended before the two-hour window at elapsed {0:N1} min (device epoch {1:N3})" -f $coverageMinutes, $dreamEndEpoch)) }
if ($startupDetected -and $settledVolume -gt $MaxStartupVolume) { $anomalies.Add(("Startup volume settled above limit: {0}" -f $settledVolume)) }
if ($lateVolSamples.Count -gt 0) { $anomalies.Add(("STREAM_MUSIC volume above {0} in {1} post-startup samples" -f $MaxStartupVolume, $lateVolSamples.Count)) }
if ($manualVolChangeSeen) { $anomalies.Add('ScreenSaverVolume log contains Manual volume change observed (restoration disabled for that session by design)') }
if ($deltaPa -gt 0 -or $photoSameAuto -gt 0) { $anomalies.Add(("Unexpected same-cycle photo repeats observed: stat delta={0}, entries={1}" -f $deltaPa, $photoSameAuto)) }
if ($deltaVa -gt 0 -or $videoSameAsset -gt 0) { $anomalies.Add(("Same-cycle video asset repeats observed: stat delta={0}, entries={1}" -f $deltaVa, $videoSameAsset)) }
if ($playbackInterruptions -gt 0) { $anomalies.Add(("Spotify playing->non-playing transitions={0}; recoveries back to playing={1}" -f $playbackInterruptions, $playbackRecoveries)) }
if ($videoLogCounts['rotation_service_unavailable'] -gt 0 -or $videoLogCounts['preparation_failed'] -gt 0) { $anomalies.Add(("Video infrastructure events: service_unavailable={0}, preparation_failed={1}" -f $videoLogCounts['rotation_service_unavailable'], $videoLogCounts['preparation_failed'])) }
if ($videoLogCounts['video_incompatible'] -gt 0 -or $videoLogCounts['rotation_deferred'] -gt 0) { $anomalies.Add(("Video recovery events: video_incompatible(quarantine)={0}, rotation_deferred={1}" -f $videoLogCounts['video_incompatible'], $videoLogCounts['rotation_deferred'])) }
if ($adbErrors -gt 0) { $anomalies.Add(("ADB/sample errors during monitoring={0}" -f $adbErrors)) }
if (-not $counterReconciles -or -not $photoCounterReconciles -or -not $videoCounterReconciles -or -not $statsInvariantOk -or $seqGaps -gt 0) { $anomalies.Add(("Counter/history inconsistency: reconciles={0}/{1}/{2}; invariant={3}; seq gaps={4}" -f $counterReconciles, $photoCounterReconciles, $videoCounterReconciles, $statsInvariantOk, $seqGaps)) }
if ($p4.Executed -and $p4.RestoreOk -eq $false) { $anomalies.Add('Volume restoration after screensaver exit did not match the pre-startup volume/mute state') }
if ($anomalies.Count -eq 0) { Add-Report '- No application crashes, process restarts, unexpected same-cycle repeats, volume violations or counter inconsistencies were observed.' }
else { foreach ($a in $anomalies) { Add-Report ("- {0}" -f $a) } }
Add-Report ''
Add-Report '## Remaining items requiring human observation or owner confirmation'
Add-Report ''
Add-Report '- Audible confirmation that Spotify music is heard through the audio device during a normal session (automated evidence is playback state, logcat and startup history only).'
Add-Report '- Visual confirmation that photographs and videos render correctly on the TV screen, including transitions, companion photos and video motion/clipping (automated evidence is presentation history and logcat).'
Add-Report '- Visual inspection of System Health, Media rotation, recent-media thumbnail images and D-pad focus changes on the TV (screenshots and UI XML retained where automation succeeded).'
Add-Report '- Visual duplicate assessment: only exact asset IDs, Immich duplicateId metadata and footage ranges are evaluated; visually similar media is not classified as duplicate (Unknown where evidence is insufficient).'
Add-Report '- Items marked REVIEW/UNVERIFIED or FAIL in the criteria table above, plus any Phase 4 screenshots needing owner visual confirmation.'
Add-Report ''
Add-Report '## Evidence index (this folder)'
Add-Report ''
Add-Report '- ACCEPTANCE_REPORT.md / ACCEPTANCE_REPORT.txt - this report'
Add-Report '- events.log - timestamped script events and key ScreenSaver logcat lines'
Add-Report '- samples.csv - ~30 s samples (elapsed, pid, memory, volume, Spotify state, rotation counters)'
Add-Report '- presentations.csv - observed recent-media presentation entries captured by polling'
Add-Report '- transcript.txt - full PowerShell transcript of the run'
Add-Report '- screenshots/ - ADB screencap PNG files (monitor-end, System Health, Media rotation, recent media, selected row, after HOME)'
Add-Report '- ui/ - uiautomator hierarchy XML dumps from Phase 4'
Add-Report '- crash-events.log (when present), retrieval-script-output.txt, screensaver-diagnostics-*.txt (sanitized retrieval report)'
Add-Report ''
Add-Report '## Limitations and honesty notes'
Add-Report ''
Add-Report '- Qualification sends HOME before each of three natural idle intervals. Phase 4 sends HOME, opens MainActivity for System Health views, sends D-pad keyevents and returns HOME. No logcat clear, settings/data change, rotation reset, rebuild/reinstall, Pi change, commit or push.'
Add-Report '- The NDJSON recent-media history is bounded to 500 presentations; monitoring stored each newly observed entry in presentations.csv and cross-checked against the persistent cumulative stats file (authoritative over the whole window).'
Add-Report '- If the script attached after the dream had already started, startup timing/volume evidence comes from app logcat timestamps (ScreenSaverDiscovery/ScreenSaverVolume) and startup history; this is stated in the Phase 2 lines.'
Add-Report '- Category index 9 corresponds to the 10th sidebar entry (System overview & health) on the tested TV build; if the screen differs, retained UI dumps show the actual state.'
Add-Report ''
$reportText = ($report -join "`r`n")
[System.IO.File]::WriteAllText($reportPath, $reportText, (New-Object System.Text.UTF8Encoding($false)))
[System.IO.File]::WriteAllText($reportTextPath, $reportText, (New-Object System.Text.UTF8Encoding($false)))
try { Set-Clipboard -Value $reportText } catch { Write-Host "Clipboard copy failed: $($_.Exception.Message)" -ForegroundColor Yellow }
Write-Host ''
Write-Host ("RESULT: {0} - {1} PASS, {2} FAIL, {3} REVIEW/UNVERIFIED" -f $overall, $passCount, $failCount, $reviewCount) $(if ($overall -eq 'PASS') { 'Green' } else { 'Red' })
Write-Host ("Report saved: {0}" -f $reportPath) -ForegroundColor Green
Write-Host ("Acceptance report copied to clipboard. Evidence folder: {0}" -f $OutputDirectory) -ForegroundColor Green
if ($overall -eq 'PASS') {
    Write-Host ("OK  {0} {1} complete - report saved and copied to clipboard." -f $scriptName, $scriptVersion) -ForegroundColor Green
} else {
    Write-Host ("FAIL  {0} {1} complete - see report." -f $scriptName, $scriptVersion) -ForegroundColor Red
}
Stop-Transcript | Out-Null
if ($overall -eq 'PASS') { exit 0 }
exit 1

Clear-Host
# Read-only verification for Start-ScreenSaverPhysicalAcceptance.ps1 (v2.1-r6-r12 tooling correction).
# Covers startup-only/fail-fast preservation, AS-01 (R6-R12 version label) and AS-02 (aligned Phase 3
# baseline/window), including a simulated three-startup qualification followed by extended monitoring.
$ErrorActionPreference = 'Stop'
$source = Join-Path $PSScriptRoot 'Start-ScreenSaverPhysicalAcceptance.ps1'
$tokens = $null
$errors = $null
$ast = [System.Management.Automation.Language.Parser]::ParseFile($source, [ref]$tokens, [ref]$errors)
if ($errors.Count -ne 0) { throw "Acceptance script has $($errors.Count) parse errors" }
foreach ($name in @('Test-StartupQualification', 'Get-PostQualificationMode', 'Test-HealthVersionLabel',
        'Get-MonitoringEventBoundary', 'Test-MonitoringEvent', 'Split-MonitoringWindow', 'Get-StatVal')) {
    $fn = $ast.Find({ param($n) $n -is [System.Management.Automation.Language.FunctionDefinitionAst] -and $n.Name -eq $name }, $true)
    if ($null -eq $fn) { throw "Missing production function $name" }
    . ([scriptblock]::Create($fn.Extent.Text))
}
function Assert-Equal([object]$Expected, [object]$Actual, [string]$Case) {
    if ($Expected -ne $Actual) { throw "$Case expected '$Expected', got '$Actual'" }
}
$code = [IO.File]::ReadAllText($source)

# --- Startup qualification, startup-only and fail-fast behaviour (unchanged) ---
Assert-Equal $true (Test-StartupQualification -Volume $true -Spotify $true -Photo $true -Video $true -Overlay $true -Diagnostics $true) 'All mandatory checks'
foreach ($field in @('Volume', 'Spotify', 'Photo', 'Video', 'Overlay', 'Diagnostics')) {
    $checks = @{ Volume = $true; Spotify = $true; Photo = $true; Video = $true; Overlay = $true; Diagnostics = $true }
    $checks[$field] = $false
    Assert-Equal $false (Test-StartupQualification @checks) "$field failure"
}
Assert-Equal 'startup-report' (Get-PostQualificationMode -StartupOnly $true) 'Startup-only mode'
Assert-Equal 'extended-monitor' (Get-PostQualificationMode -StartupOnly $false) 'Full mode'

# --- AS-01: R6-R12 version validation and report labels ---
Assert-Equal $true (Test-HealthVersionLabel -Text '2.10.2-r6-r12 (53)  ·  SPRINT_010_BUILD_001') 'R6-R12 System Health label accepted'
Assert-Equal $false (Test-HealthVersionLabel -Text '2.10.2-r6-r11 (52)  ·  SPRINT_010_BUILD_001') 'R6-R11 label rejected'
Assert-Equal $false (Test-HealthVersionLabel -Text '') 'empty label rejected'
if ($code -match '2\.10\.2-r6-r11') { throw 'Stale R6-R11 version label remains in acceptance script' }
if ($code -notmatch 'HealthVersionShown = Test-HealthVersionLabel -Text \$txtHealth') { throw 'Phase 4 does not use Test-HealthVersionLabel' }
if ($code -notmatch 'version label 2\.10\.2-r6-r12 shown=\{1\}') { throw 'Phase 4 result evidence does not name R6-R12' }
if ($code -notmatch 'version label 2\.10\.2-r6-r12 present=\{1\}') { throw 'Phase 4 report line does not name R6-R12' }

# --- AS-02: aligned monitoring baseline, timestamp and observed event window ---
# Simulated three-startup qualification (three cycles) followed by extended monitoring.
$phase1Stats = @{ p = 10; pc = 8; vc = 2; pnc = 0; nc = 0; ls = 10 }
$cumulative = @{ p = 10; pc = 8; vc = 2; pnc = 0; nc = 0; ls = 10 }
$seq = 10
$cycleWindow = New-Object System.Collections.Generic.List[object]
for ($cycle = 1; $cycle -le 3; $cycle++) {
    $cycleWindow.Clear()
    $addPhoto = if ($cycle -lt 3) { 1 } else { 2 }
    for ($i = 1; $i -le $addPhoto; $i++) {
        $seq++
        $cycleWindow.Add([pscustomobject]@{ Kind = 'photo'; Counted = $true; Seq = $seq; At = 1000000 + $seq * 100; Qualification = $cycle })
        $cumulative['p']++; $cumulative['pc']++
    }
    $seq++
    $cycleWindow.Add([pscustomobject]@{ Kind = 'video'; Counted = $true; Seq = $seq; At = 1000000 + $seq * 100; Qualification = $cycle })
    $cumulative['p']++; $cumulative['vc']++
    $cumulative['ls'] = $seq
    Assert-Equal $true (Test-StartupQualification -Volume $true -Spotify $true -Photo $true -Video $true -Overlay $true -Diagnostics $true) "Qualification cycle $cycle"
}
$qualificationEvents = $cycleWindow.ToArray()
$baselineStats = $cumulative.Clone()
$boundary = Get-MonitoringEventBoundary -BaselineStats $baselineStats -BaselineDeviceSec 2000 -BaselineHostMs 2000000
Assert-Equal 17 $boundary.BaselineSeq 'Baseline sequence captured from cumulative stats'
Assert-Equal 2000000 $boundary.BaselineMs 'Baseline device timestamp derived from device epoch'
$windowEvents = New-Object System.Collections.Generic.List[object]
foreach ($ev in $qualificationEvents) { $windowEvents.Add($ev) }
$monitoringSpec = @(
    @{ Kind = 'photo'; Counted = $true },
    @{ Kind = 'photo'; Counted = $true },
    @{ Kind = 'photo'; Counted = $true },
    @{ Kind = 'photo'; Counted = $false },
    @{ Kind = 'video'; Counted = $true }
)
foreach ($spec in $monitoringSpec) {
    $seq++
    $windowEvents.Add([pscustomobject]@{ Kind = $spec.Kind; Counted = $spec.Counted; Seq = $seq; At = 2000000 + $seq * 100; Qualification = 0 })
    $cumulative['p']++
    if ($spec.Kind -eq 'photo' -and $spec.Counted) { $cumulative['pc']++ }
    elseif (-not $spec.Counted) { $cumulative['pnc']++; $cumulative['nc']++ }
    elseif ($spec.Kind -eq 'video') { $cumulative['vc']++ }
    $cumulative['ls'] = $seq
}
$finalStats = $cumulative
$split = Split-MonitoringWindow -Events $windowEvents -Boundary $boundary
$monitoringEvents = $split.Monitoring
Assert-Equal 5 $monitoringEvents.Count 'Monitoring window excludes startup qualification events'
Assert-Equal 3 $split.Qualification.Count 'Qualification events stay outside the monitoring window'
Assert-Equal 0 @($monitoringEvents | Where-Object { $_.Qualification -gt 0 }).Count 'No qualification event may appear in monitoring statistics'
$deltaP = (Get-StatVal $finalStats 'p') - (Get-StatVal $baselineStats 'p')
$deltaPc = (Get-StatVal $finalStats 'pc') - (Get-StatVal $baselineStats 'pc')
$deltaPnc = (Get-StatVal $finalStats 'pnc') - (Get-StatVal $baselineStats 'pnc')
$deltaVc = (Get-StatVal $finalStats 'vc') - (Get-StatVal $baselineStats 'vc')
$monitorPhotos = @($monitoringEvents | Where-Object { $_.Kind -eq 'photo' }).Count
$monitorVideos = @($monitoringEvents | Where-Object { $_.Counted -and $_.Kind -eq 'video' }).Count
Assert-Equal 5 $deltaP 'Presentation delta covers the extended monitoring period only'
Assert-Equal $true ($deltaP -eq $monitoringEvents.Count) 'Presentation delta reconciles with the monitoring window'
Assert-Equal $true (($deltaPc + $deltaPnc) -eq $monitorPhotos) 'Photo counters reconcile with the monitoring window'
Assert-Equal $true ($deltaVc -eq $monitorVideos) 'Video counters reconcile with the monitoring window'
Assert-Equal $true ((Get-StatVal $finalStats 'p') -eq ((Get-StatVal $finalStats 'pc') + (Get-StatVal $finalStats 'vc') + (Get-StatVal $finalStats 'nc'))) 'Final cumulative invariant p=pc+vc+nc'
$misaligned = (Get-StatVal $finalStats 'p') - (Get-StatVal $phase1Stats 'p')
Assert-Equal $false ($misaligned -eq $windowEvents.Count) 'Pre-correction Phase 1 baseline cannot reconcile with the monitoring window'
Assert-Equal $true ($misaligned -eq 12 -and $windowEvents.Count -eq 8) 'Demonstrates the AS-02 mismatch the correction removes'

# Legacy entries without a sequence fall back to the aligned monitoring timestamp.
$legacyBoundary = Get-MonitoringEventBoundary -BaselineStats @{ p = 1 } -BaselineDeviceSec 3000 -BaselineHostMs 3000000
Assert-Equal 0 $legacyBoundary.BaselineSeq 'Missing sequence yields zero baseline sequence'
Assert-Equal $true (Test-MonitoringEvent -Event ([pscustomobject]@{ Seq = 0; At = 3000500 }) -Boundary $legacyBoundary) 'Legacy event after baseline timestamp is monitoring'
Assert-Equal $false (Test-MonitoringEvent -Event ([pscustomobject]@{ Seq = 0; At = 2999500 }) -Boundary $legacyBoundary) 'Legacy event before baseline timestamp stays qualification'
$seqBoundary = [pscustomobject]@{ BaselineSeq = 7; BaselineMs = 9999999; BaselineHostMs = 0 }
Assert-Equal $true (Test-MonitoringEvent -Event ([pscustomobject]@{ Seq = 8; At = 1 }) -Boundary $seqBoundary) 'Sequence boundary wins over timestamp when present'
Assert-Equal $false (Test-MonitoringEvent -Event ([pscustomobject]@{ Seq = 7; At = 99999999 }) -Boundary $seqBoundary) 'Sequence equal to baseline is not monitoring'

# --- Production wiring, phase ordering and fail-fast checks ---
if ($code -notmatch 'statsMonitorBase = Get-RecentStats') { throw 'Phase 3 monitoring stats baseline missing' }
if ($code -notmatch 'Split-MonitoringWindow -Events \$windowEvents -Boundary \$monitorBoundary') { throw 'Phase 3 event window split missing' }
if (-not $code.Contains('$deltaP = (Get-StatVal $statsFinal ''p'') - (Get-StatVal $statsMonitorBase ''p'')')) { throw 'Phase 3 presentation delta is not aligned to the monitoring baseline' }
if ($code.Contains("- (Get-StatVal `$statsBase '")) { throw 'Phase 3 delta still uses the Phase 1 stats baseline' }
if ($code -notmatch 'videoMonitorBase\.Cycle, \$videoFinal\.Cycle') { throw 'Phase 3 video rotation baseline is not aligned to the monitoring baseline' }
if ($code -notmatch 'foreach \(\$w in \$monitorEvents\)') { throw 'Sequence checks are not restricted to the monitoring window' }
$startupOnlyIdx = $code.IndexOf('Three-startup qualification PASS; report: $reportPath')
$baselineIdx = $code.IndexOf('$statsMonitorBase = Get-RecentStats')
$monitorIdx = $code.IndexOf('$monitorDeadlineEpoch = (Get-DeviceEpoch)')
if ($startupOnlyIdx -lt 0 -or $baselineIdx -lt 0 -or $monitorIdx -lt 0) { throw 'Required phase-order markers missing' }
if (-not ($startupOnlyIdx -lt $baselineIdx)) { throw 'Phase 3 baseline capture must occur after the -StartupOnly exit' }
if (-not ($baselineIdx -lt $monitorIdx)) { throw 'Phase 3 baseline capture must occur before monitoring starts' }
if ($code.IndexOf('Write-StartupFailureReport "Startup $startupCycle/3 criteria') -gt $baselineIdx) { throw 'Fail-fast check occurs after the monitoring baseline' }
if ($code.IndexOf('Write-StartupFailureReport "Startup $startupCycle/3 criteria') -gt $monitorIdx) { throw 'Fail-fast check occurs after monitoring starts' }
if ($code -notmatch 'for \(\$startupCycle = 1; \$startupCycle -le 3;') { throw 'Missing three-cycle qualification' }
if (-not $code.Contains("Send-Key 'KEYCODE_HOME'")) { throw 'Natural idle timer reset missing' }
$failFn = $ast.Find({ param($n) $n -is [System.Management.Automation.Language.FunctionDefinitionAst] -and $n.Name -eq 'Write-StartupFailureReport' }, $true)
if ($null -eq $failFn) { throw 'Missing Write-StartupFailureReport' }
if ($failFn.Extent.Text -notmatch 'exit 1') { throw 'Fail-fast report must exit non-zero' }
if ($failFn.Extent.Text -notmatch 'Extended monitoring and Phase 4 will not run') { throw 'Fail-fast must stop before monitoring' }
Write-Host 'PASS: AS-01 R6-R12 version validation, AS-02 aligned monitoring baseline/window, simulated three-startup qualification + monitoring, startup-only and fail-fast.' -ForegroundColor Green



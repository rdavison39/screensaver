param(
    [string]$CandidateApk,
    [string]$CandidateSha256,
    [string]$TvSerial,
    [string]$PiAlias = 'RaspberryPi-Home',
    [string]$PreparedPiImage,
    [string]$Fixture,
    [ValidateSet(43,44)][int]$TargetVersionCode = 43
)

Clear-Host
$ErrorActionPreference = 'Stop'

function Resolve-State([int]$TvCode, [string]$ServerVersion) {
    $oldServer = '2.10.0-dev1-r6'
    $newServer = if ($TargetVersionCode -eq 44) { '2.10.0-dev1-r6-r3' } else { '2.10.0-dev1-r6-r2' }
    if ($TargetVersionCode -eq 44) {
        if ($TvCode -in 42,43 -and $ServerVersion -in $oldServer,'2.10.0-dev1-r6-r2') { return 'Verified baseline for direct R3 upgrade' }
        if ($TvCode -in 42,43 -and $ServerVersion -eq $newServer) { return 'R3 server complete; verify receipt before TV update' }
        if ($TvCode -eq 44 -and $ServerVersion -eq $newServer) { return 'Both R3 components complete; verify only' }
        if ($TvCode -eq 44 -and $ServerVersion -in $oldServer,'2.10.0-dev1-r6-r2') {
            return 'R3 TV complete; reconcile server and collector before acceptance'
        }
        throw 'Unexpected TV or server version. Preserve checkpoints and review live state.'
    }
    if ($TvCode -eq 42 -and $ServerVersion -eq $oldServer) { return 'Verified baseline' }
    if ($TvCode -eq 42 -and $ServerVersion -eq $newServer) { return 'Server complete; verify its receipt before TV update' }
    if ($TvCode -eq 43 -and $ServerVersion -eq $newServer) { return 'Both complete; verify only' }
    if ($TvCode -eq 43 -and $ServerVersion -eq $oldServer) { return 'TV complete; verify service compatibility and pending server step' }
    throw 'Unexpected TV or server version. Preserve checkpoints and review live state.'
}

if ($Fixture) {
    $test = Get-Content -LiteralPath $Fixture -Raw | ConvertFrom-Json
    Resolve-State ([int]$test.tvCode) ([string]$test.serverVersion)
    exit
}

if (!$CandidateApk -or $CandidateSha256 -notmatch '^[A-Fa-f0-9]{64}$' -or !$TvSerial) {
    throw 'Provide CandidateApk, CandidateSha256 and TvSerial.'
}
if ($PiAlias -notmatch '^[A-Za-z][A-Za-z0-9_-]+$' -or $TvSerial -notmatch '^[A-Za-z0-9_.:-]+$') {
    throw 'Use the approved SSH alias and ADB serial.'
}
if ((Get-FileHash -LiteralPath $CandidateApk -Algorithm SHA256).Hash -ne $CandidateSha256) {
    throw 'Candidate checksum differs.'
}
$sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$adb = Join-Path $sdk 'platform-tools\adb.exe'
$builder = @(Get-ChildItem -LiteralPath (Join-Path $sdk 'build-tools') -Directory | Sort-Object Name -Descending |
    Where-Object { (Test-Path (Join-Path $_.FullName 'apksigner.bat')) -and (Test-Path (Join-Path $_.FullName 'aapt2.exe')) } |
    Select-Object -First 1)
if ($builder.Count -ne 1) { throw 'Android build tools missing.' }
$signer = Join-Path $builder[0].FullName 'apksigner.bat'
$aapt = Join-Path $builder[0].FullName 'aapt2.exe'
$cert = (& $signer verify --print-certs $CandidateApk | Out-String)
if ($LASTEXITCODE -ne 0) { throw 'Candidate signature verification failed.' }
$wantSigner = 'A4209209AE31461CFCA8CAE3D6493998A583AFB9346E946D3CA5910F23FFC564'
$certificates = @([regex]::Matches($cert,'(?im)^(?:V[1-4][ \t]+)?Signer[^\r\n]*? certificate SHA-256 digest:[ \t]*([0-9a-f]{64})[ \t\r]*$') |
    ForEach-Object { $_.Groups[1].Value.ToUpperInvariant() } | Select-Object -Unique)
if ($certificates.Count -ne 1 -or $certificates[0] -ne $wantSigner) { throw 'Candidate signer differs.' }
$badging = @(& $aapt dump badging $CandidateApk)
$badgingExit = $LASTEXITCODE
$apkInfo = $badging | Where-Object { $_ -like 'package:*' } | Select-Object -First 1
$targetName = if ($TargetVersionCode -eq 44) { '2.10.0-dev1-r6-r3' } else { '2.10.0-dev1-r6-r2' }
$apkExpected = "^package: name='ca\.thedavisons\.screensaver' versionCode='$TargetVersionCode' versionName='$([regex]::Escape($targetName))'"
if ($badgingExit -ne 0 -or $apkInfo -notmatch $apkExpected) {
    throw 'Candidate version differs.'
}
$app = 'ca.thedavisons.screensaver'
$state = (& $adb -s $TvSerial get-state | Out-String).Trim()
if ($LASTEXITCODE -ne 0 -or $state -ne 'device') { throw 'Sony ADB transport unavailable.' }
$info = & $adb -s $TvSerial shell dumpsys package $app
if ($LASTEXITCODE -ne 0) { throw 'Unable to read installed version.' }
$version = [regex]::Match(($info -join "`n"),'(?m)^\s*versionCode=(42|43|44)\b')
if (!$version.Success) { throw 'The TV package is outside the verified upgrade pair.' }
$tvCode = [int]$version.Groups[1].Value
$installed = @(& $adb -s $TvSerial shell pm path $app)
if ($LASTEXITCODE -ne 0 -or $installed.Count -ne 1 -or $installed[0] -notmatch '^package:(/[A-Za-z0-9_./=+~-]+/base\.apk)\s*$') {
    throw 'Could not identify the installed base APK.'
}
$path = $Matches[1]
$installedHash = (& $adb -s $TvSerial shell sha256sum $path | Out-String)
if ($LASTEXITCODE -ne 0 -or $installedHash -notmatch '^([a-fA-F0-9]{64})\s') { throw 'Installed APK hash unavailable.' }
$expectedTv = if ($tvCode -eq 42) { '397319A3E1CF7DA46BB43C4DD5D9F63C8A9764667DAC6F4F511FD2137BCE382D' }
    elseif ($tvCode -eq 43 -and $TargetVersionCode -eq 44) { '45DFC8FCBE8F26725270DC7FE46BD4AC225D5865D59E35D464471708A3639431' }
    else { $CandidateSha256 }
if ($Matches[1] -ne $expectedTv) { throw 'Installed APK does not match the verified upgrade pair.' }

$probe = [IO.File]::ReadAllBytes((Join-Path $PSScriptRoot 'probe-live.py'))
$encoded = [Convert]::ToBase64String($probe)
$json = $encoded | ssh.exe -T -o BatchMode=yes -o ConnectTimeout=8 $PiAlias "tr -d '\r\n' | base64 -d | python3 -"
if ($LASTEXITCODE -ne 0) { throw 'Pi preflight failed.' }
$report = $json -join "`n" | ConvertFrom-Json
if (!$report.compatible -or !$report.healthy -or !$report.collectorActive) { throw 'Pi image, service, VPN binding or collector is not verified.' }
$expectedPi = if ($report.version -eq '2.10.0-dev1-r6') {
    'sha256:fe0e0cbe40839bb32feeb9f10e62260c66a801b5c4f48ed5f34d754ce15e04a3'
} else { $PreparedPiImage }
if (!$expectedPi -or $report.image -ne $expectedPi) { throw 'Running Pi image differs from the expected receipt.' }
"TV version code $tvCode. Pi $($report.version). Preserved Compose files $($report.composeFiles)."
Resolve-State $tvCode $report.version

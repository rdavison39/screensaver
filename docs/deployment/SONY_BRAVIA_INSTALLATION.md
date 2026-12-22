# Sony Bravia installation and recovery

Owner procedure for Sprint 003 Phase B. Use Android SDK Platform-Tools and the project’s Gradle toolchain. Enable developer options and authorized debugging on the TV while testing. Choose the TV's actual connection details from its settings. USB debugging or the TV's supported network debugging workflow may vary by model and Android version.

## Build and preserve the previous APK

Keep the BUILD_005 APK from commit 0338356 and tag SPRINT_003_BUILD_005-checkpoint as a separate, labelled file. Keep its signer available. If it must be rebuilt, use a separate checkout at that tag with the same toolchain and signing key. Compare signing certificate fingerprints with apksigner verify --print-certs from the Android SDK Build-Tools. An upgrade requires a compatible signer.

~~~powershell
Clear-Host
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
Get-FileHash '.\app\build\outputs\apk\debug\app-debug.apk' -Algorithm SHA256
~~~

The debug APK is app/build/outputs/apk/debug/app-debug.apk. Copy the prior APK elsewhere before building if it still occupies that path.

## Connect and verify the target

On TVs with wireless debugging pairing, run adb pair with the address and pairing port shown by the TV and enter its pairing code interactively. Use the separate connection port displayed by the TV for adb connect. On a TV that already exposes authorized network ADB, use its displayed connection address directly. For USB, approve the computer on the TV and skip adb connect.

~~~powershell
Clear-Host
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb devices -l
# Network ADB only. Replace the placeholder with the TV's observed address and connection port.
# & $adb connect '<TV-address:connection-port>'
& $adb devices -l
$tvSerial = Read-Host 'Enter the exact verified Sony Bravia serial from adb devices'
if ([string]::IsNullOrWhiteSpace($tvSerial)) { throw 'TV serial is required' }
& $adb -s $tvSerial shell getprop ro.product.manufacturer
& $adb -s $tvSerial shell getprop ro.product.model
& $adb -s $tvSerial shell dumpsys package ca.thedavisons.screensaver |
    Select-String 'versionCode=|versionName='
~~~

Confirm the reported manufacturer, model and baseline version before proceeding. The following blocks use the same PowerShell session and verified serial.

## Install over the existing app

Run only after owner approval and target verification. The replace install preserves the app's data when package and signature are compatible. If it fails, retain the error and stop to investigate.

~~~powershell
Clear-Host
& $adb -s $tvSerial install -r '.\app\build\outputs\apk\debug\app-debug.apk'
if ($LASTEXITCODE -ne 0) { throw 'Upgrade failed' }
& $adb -s $tvSerial shell dumpsys package ca.thedavisons.screensaver |
    Select-String 'versionCode=|versionName='
~~~

For the current BUILD_006B APK expect versionName 2.3.1 and versionCode 20. Build 19 was the earlier Phase B baseline. Verify the actual APK before installing.

## Open ScreenSaver settings

~~~powershell
Clear-Host
& $adb -s $tvSerial shell am start -n ca.thedavisons.screensaver/.MainActivity
~~~

Verify the setup header, retained settings and masked key. For owner-controlled credential replacement, create and save the replacement privately, verify connection and the production photo source, then revoke the previous key. A replacement key creates a new inventory, cache and shuffle identity even when the account is the same. Existing old-scope entries remain quarantined, subject to normal cache eviction.

Use the TV remote to select ScreenSaver under the Sony Bravia system screensaver or ambient settings and choose Start now if offered. Menu labels and navigation vary by firmware. The Phase B checklist covers idle activation and normal exit separately.

## Collect evidence and disconnect

Choose Export diagnostics in ScreenSaver settings using the dedicated activity command above. Save using the system picker when offered. If the app reports a Downloads filename, pull that exact file. On older Android TVs without a picker, the debug private report is available with run-as. The private debug report is written even when the picker is cancelled.

~~~powershell
Clear-Host
& $adb -s $tvSerial logcat -d -s ScreenSaverDiscovery MyDreamService
& $adb -s $tvSerial shell run-as ca.thedavisons.screensaver cat no_backup/screensaver-diagnostics.txt
# If the app reported a Downloads filename, substitute it explicitly.
# & $adb -s $tvSerial pull '/sdcard/Download/<reported-filename>' .
& $adb -s $tvSerial shell dumpsys meminfo ca.thedavisons.screensaver
& $adb -s $tvSerial shell run-as ca.thedavisons.screensaver du -k no_backup/playback-v1 databases
~~~

Review evidence locally before sharing. Disconnect the approved network ADB session and disable debugging on the TV if no longer needed.

~~~powershell
Clear-Host
& $adb disconnect $tvSerial
~~~

For USB, unplug the debugging cable instead.

## Rollback and recovery

Android may reject an older version code even with matching signatures. Developer downgrade flags depend on build and device policy. BUILD_006 adds no database schema change relative to BUILD_005, but old software would restore its older credential and transport behavior. A downgrade should be separately approved and its data compatibility checked. Preserve both APKs and the historical Git checkpoint. Prefer a safe configuration correction or a separately approved forward recovery build carrying known-good code and a higher version code. Retain local data when diagnosing signer, package or version errors. Uninstall and package-data clearing are destructive recovery options that require explicit approval.

## BUILD_006B upgrade note

For build 20, follow the same verified-device replace-install procedure. Expect versionName 2.3.1, versionCode 20 and the label Ron's ScreenSaver. Preserve the previous compatible build 19 APK separately. The owner also retained the historical build 9 APK before the build 19 upgrade. After an owner-approved install, check the launcher banner and icon, retained settings and the separate historical server contact and inventory refresh times. Use the standalone MainActivity command above to open settings. Android version-code and signer restrictions still apply to rollback. Build 20 changes no inventory, cache or shuffle format.

## Sprint 004 BUILD_001C accepted deployment

- Version: 2.4.3 / 24.
- Device: Sony Bravia BRAVIA 4K UR2.
- In-place installation succeeded December 1, 2026.
- APK checksum and installed version validation passed.
- MainActivity launched successfully.
- Owner accepted the visual result.
- Full host regression: 48 passed, zero failures.

Preserve the accepted APK privately outside Git.
Do not uninstall or clear application data during upgrades.

See docs/testing/SPRINT_004_BUILD_001C_ACCEPTANCE.md
for the complete release record.

- APK: ScreenSaver_2.4.3_BUILD_001C.apk
- Size: 21123101 bytes
- SHA-256: 3D3D8B29842D08D4D36A7278DFD09369286D1FD564C5E3FA5503082B87DE6D8A

## R6-R10 (51) current installation and diagnostics

The installed package is `ca.thedavisons.screensaver`, versionCode 51 / `2.10.1-r6-r10`. The reviewed replacement APK is `working_files/candidates/R6_R10_CANDIDATE-20261217-234242-288/app-debug.apk`, SHA-256 `622DC6AE05722A79A962BE87CE70DA72114D5D4EC0965064808E01288C70F113`. The 2026-12-18 owner-authorized in-place install succeeded with compatible signing and preserved all 571 application data files. Use the [release record](../testing/R6_R10_51_RELEASE.md) and local `working_files/reports/R6_R10_INSTALL_20261218/INSTALL_REPORT.md` for the exact evidence and remaining acceptance items. Earlier build-20 instructions above are historical; verify the intended APK, version, signer and approved device before any future install. No installation is authorized by this documentation alone.

For routine read-only diagnostics, inspect ScreenSaver settings and export its sanitized diagnostics, or use the local read-only monitor `working_files/reports/R6_R10_INSTALL_20261218/Monitor-R6R10VideoRecovery.ps1`. Its saved log records cycle, seen, deferred and quarantine counts and video stage events. The normal screensaver must run naturally for automatic-rotation evidence; the Settings continuous test bypasses automatic rotation. Do not reset history or change settings merely to reproduce the cycle tail. Check the actual package identity and service health before interpreting a photo-only period. Keep secrets and full private preference files out of shared logs.

Standalone PowerShell command to open the ScreenSaver settings screen on the approved TV (read-only navigation; opening settings may end the current dream session):

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb -s '192.168.0.38:5555' shell am start -n ca.thedavisons.screensaver/.MainActivity
if ($LASTEXITCODE -ne 0) { throw 'ScreenSaver settings did not open.' }
```

The VideoPrep service is separately managed on the Raspberry Pi and requires its own approved deployment and private configuration. This runbook does not authorize Pi or TV changes. The retained version-50 APK remains the recovery source; Android downgrade and data compatibility must be assessed and explicitly approved before use.

## R6-R11 (52) candidate and read-only diagnostics

Candidate `working_files\candidates\R6_R11_CANDIDATE-20261218-200737332\app-debug.apk` (versionCode 52 / `2.10.2-r6-r11`, 24,541,261 bytes, SHA-256 `2A284D96B60FCAE6752D64BC5EA53C8A7FD5089D349EF6B4056F7B6B24C8FFBC`, v2 signer matches installed R6-R10) is prepared for independent review and owner physical acceptance. It is **not installed**; the production TV remains on R6-R10 (51). No installation is authorized by this document.

For a passive, read-only diagnostic retrieval with automatic report saving, clipboard copy and green completion confirmation, run the maintained script from a normal PowerShell window (ADB connected, no TV/Pi changes):

```powershell
Clear-Host
& '.\tools\diagnostics\Get-ScreenSaverDiagnostics.ps1' -Tv '192.168.0.38:5555'
```

The script reads only package identity, the whitelisted `no_backup/startup-music-history.json`, `no_backup/recent-media-history.ndjson`, `no_backup/recent-media-stats.json` and `no_backup/screensaver-diagnostics.txt` files, existing logcat lines for the ScreenSaver tags (never `logcat -c`) and the `STREAM_MUSIC` excerpt. It never reads token, relay-key, pairing or credential preference files. R6-R11 adds 20 startup sessions (24 KB/30 days) and 500 recent presentations (256 KB/7 days) of bounded history.

## R6-R12 (53) installation, verification and recovery (previous release)

The installed package is `ca.thedavisons.screensaver`, versionCode **53** / `2.10.2-r6-r12` — the
owner-accepted final operational release. It was installed in place on the Sony Bravia
(`192.168.0.38:5555`) with `adb install -r` on 2026-12-20 22:14:14–22:14:19 EST (exit 0), keeping
`firstInstallTime` 2026-05-24 11:57:42 and the existing v2 signing certificate. All 582/582
application-data files were byte-identical before and after. Reviewed APK:
`working_files/candidates/R6_R12_CANDIDATE-20261220-151946/app-debug.apk`, 24,557,645 bytes,
SHA-256 **`6D60F10ECB5FC16E135B611F39EF634AE1D49BA450E732AC0A2F3A9A5EF12326`** (the pulled on-device
copy is byte-identical). See the [release record](../testing/R6_R12_53_RELEASE.md) for verification,
the physical acceptance outcome and accepted limitations. No installation is authorized by this
documentation alone.

Read-only identity check (no TV or app changes; pulls the installed APK to a local temporary file for
hashing, then removes it):

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$tv = '192.168.0.38:5555'
& $adb -s $tv shell dumpsys package ca.thedavisons.screensaver | Select-String 'versionCode|versionName|firstInstallTime|lastUpdateTime'
$apkPath = ((& $adb -s $tv shell pm path ca.thedavisons.screensaver) -replace '^package:','').Trim()
$tmp = Join-Path $env:TEMP 'screensaver-installed-check.apk'
& $adb -s $tv pull $apkPath $tmp | Out-Null
(Get-FileHash -LiteralPath $tmp -Algorithm SHA256).Hash
Remove-Item -LiteralPath $tmp -Force
```

The expected on-device APK SHA-256 is `6d60f10ecb5fc16e135b611f39ef634ae1d49ba450e732ac0a2f3a9a5ef12326`
and the expected version label is `2.10.2-r6-r12` (the settings header shows `2.10.2-r6-r12 (53)`).

Standalone PowerShell command to open the ScreenSaver settings screen on the approved TV (read-only
navigation; opening settings may end the current dream session):

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb -s '192.168.0.38:5555' shell am start -n ca.thedavisons.screensaver/.MainActivity
if ($LASTEXITCODE -ne 0) { throw 'ScreenSaver settings did not open.' }
```

Read-only diagnostic retrieval with automatic report saving, clipboard copy and green completion:

```powershell
Clear-Host
& '.\tools\diagnostics\Get-ScreenSaverDiagnostics.ps1' -Tv '192.168.0.38:5555'
```

Physical acceptance tooling (read-only apart from sending `KEYCODE_HOME` to start each idle interval;
never clears logcat, changes settings/history or resets data). Version **2.1-r6-r12**; three natural
five-minute startups must pass before the two-hour monitoring begins, and any unmet mandatory
criterion stops the run with an immediate failure report:

```powershell
Clear-Host
& '.\tools\diagnostics\Start-ScreenSaverPhysicalAcceptance.ps1' -Tv '192.168.0.38:5555' -MonitorMinutes 120 -SampleSeconds 30 -StartupWaitSeconds 600
```

The 2026-12-20 automated run on this release **stopped at qualification cycle 1**: startup volume
settled at **36** against the configured maximum **35** and the script reported FAIL before
monitoring. The owner confirmed satisfactory playback, accepted the one-point volume discrepancy and
waived the remaining two qualification cycles and the two-hour monitoring; the automated run must not
be reported as PASS. Startup volume is a bounded best-effort reduction whose settled value can remain
one step above the target.

Recovery: the previous operational release **R6-R11 (52) `2.10.2-r6-r11`** is preserved as
`working_files/reports/R6_R12_INSTALL_20261220/previous-installed-52.apk` (25,229,293 bytes, SHA-256
`53BCE815304B2927D451FD036560E1659E3F74246DE9D8A22B8CB35F1C3F0C8B`) and as the
`R6_R11_CORRECTION2-20261219-084051` candidate package. Rolling back would be a separately authorized
downgrade with version-code and data-compatibility checks. Never uninstall or clear application data
as a routine upgrade or recovery step; keep APKs and signing material outside Git.

## R6-R14 (55) current installation, verification and recovery

The installed and owner-accepted operational release is `ca.thedavisons.screensaver`, versionCode
**55** / `2.10.4-r6-r14`, installed in place with `adb install -r` on the Sony Bravia
(`192.168.0.38:5555`) on 2026-12-22, keeping the existing v2 signing certificate. Installation and
version verification passed. Reviewed APK:
`working_files/candidates/R6_R14_55_CANDIDATE-20261222-142641/app-debug.apk`, 24,623,181 bytes,
SHA-256 **`a0da37db4d710f67cec4a22c1a52b852a7b8e8898a0b00040b76088617a9de5a`** (v2 signer
`a4209209ae31461cfca8cae3d6493998a583afb9346e946d3ca5910f23ffc564`). See the
[release record](../testing/R6_R14_55_RELEASE.md) for the defect closeout, owner operational
acceptance and unmeasured items. R6-R14 corrects DEF-031 (video rotation reliability) and DEF-032
(Spotify diagnostic ordering) and carries the R6-R13 Correction R2 Spotify monitoring work. No Pi
change is required. No installation is authorized by this documentation alone.

Read-only identity check (no TV or app changes; pulls the installed APK to a local temporary file for
hashing, then removes it):

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$tv = '192.168.0.38:5555'
& $adb -s $tv shell dumpsys package ca.thedavisons.screensaver | Select-String 'versionCode|versionName|firstInstallTime|lastUpdateTime'
$apkPath = ((& $adb -s $tv shell pm path ca.thedavisons.screensaver) -replace '^package:','').Trim()
$tmp = Join-Path $env:TEMP 'screensaver-installed-check.apk'
& $adb -s $tv pull $apkPath $tmp | Out-Null
(Get-FileHash -LiteralPath $tmp -Algorithm SHA256).Hash
Remove-Item -LiteralPath $tmp -Force
```

The expected on-device APK SHA-256 is `a0da37db4d710f67cec4a22c1a52b852a7b8e8898a0b00040b76088617a9de5a`
and the expected version label is `2.10.4-r6-r14` (the settings header shows `2.10.4-r6-r14 (55)`).

Standalone PowerShell command to open the ScreenSaver settings screen on the approved TV (read-only
navigation; opening settings may end the current dream session):

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb -s '192.168.0.38:5555' shell am start -n ca.thedavisons.screensaver/.MainActivity
if ($LASTEXITCODE -ne 0) { throw 'ScreenSaver settings did not open.' }
```

Read-only diagnostic retrieval with automatic report saving, clipboard copy and green completion:

```powershell
Clear-Host
& '.\tools\diagnostics\Get-ScreenSaverDiagnostics.ps1' -Tv '192.168.0.38:5555'
```

Recovery: the previous installed build **R6-R13 (54) Correction R2 `2.10.3-r6-r13`** is preserved as
`working_files/candidates/R6_R13_CORRECTION_R2-20261222-105610/` (APK 25,334,631 bytes, SHA-256
`61AA3CE11DB8674A44C2545575BE86B7738892772A44FB92A1A71759DC34BEE8`); earlier releases R6-R12 (53)
and R6-R11 (52) are also retained. The original R6-R13 candidate and Correction R1 failed review and
must not be installed. Rolling back would be a separately authorized downgrade with version-code,
signing and data-compatibility checks. Never uninstall or clear application data as a routine upgrade
or recovery step; keep APKs and signing material outside Git.


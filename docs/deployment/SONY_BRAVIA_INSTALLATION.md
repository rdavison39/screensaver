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

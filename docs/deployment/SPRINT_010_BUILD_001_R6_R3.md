# R6-R3 direct upgrade and rollback

The verified production baseline is the signed R6-R1 APK (42) and the R6 preparation service and collector. R2 was a development checkpoint. The reviewed R3 upgrade includes Android 44, the R3 preparation image and the unchanged R2 collector. A current verified APK, image and recovery receipt are required before separately approved activation.

1. Verify the archived APK hash and signer. Use the maintained `VideoPrep/deployment/Verify-R6-R2-Deployment.ps1` with `-TargetVersionCode 44`, the candidate path/checksum and the authorized TV serial. It reads actual Compose paths and determines whether one or both sides are already updated. The supplied image ID is required for a running changed image. Treat an unexpected state as a reconciliation checkpoint.
2. Capture any remaining private recovery for the actual running R6 image, its present Compose override, and the deployed collector files/configuration. Reuse the exact R6-R1 rollback APK and existing verified private recovery. Preserve the R2 candidate as an independent review checkpoint.
3. Stage the matching R3 image and R2 collector without changing the existing Compose project, private environment, token mount, data volume, loopback port or VPN-bound socket. Reuse the verified ARM64 image ID when available. The supplied Dockerfile supports the existing legacy builder, and the status API remains compatible. Check image identity, collector status, readiness and authenticated status before the approved in-place TV upgrade. A legacy service can supply older clients; R3 labels normalized source coverage unknown if the server supplies no measurement.
4. On a separately approved rollback, restore the recorded previous Compose image/override and collector preimages. Verify readiness and a fresh snapshot. Reuse the exact R6-R1 APK and signer for the owner's approved in-place downgrade. Preserve Android settings and application data if the platform refuses the downgrade.

Open Settings on the authorized Sony after installation when ready for physical acceptance.

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb devices
$tv = Read-Host 'Enter the authorized Sony ADB serial'
& $adb -s $tv shell am start -n ca.thedavisons.screensaver/.MainActivity
```

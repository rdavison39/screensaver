# R6-R2 development candidate and deployment checkpoints

The supported upgrade pair is the installed R6-R1 Android app (42) and the active R6 preparation service and collector, moving to Android 2.10.0-dev1-r6-r2 (43) and service/collector 2.10.0-dev1-r6-r2. The R6-R1 APK, signer, Pi image, Docker labels and running collector were checked without changing production.

The Windows verifier in `VideoPrep/deployment` is read-only. It uses the actual Android SDK, signature, version, installed APK hash and live Pi Compose labels. It resolves the current project directory, environment file and all Compose files on the Pi without printing the environment. Both completed proceeds as verification. Either mixed state proceeds from its verified receipt. Unexpected identities require reconciliation before activation.

## Separately approved installation

1. Verify the candidate APK and planned image against the receipt. Run `Verify-R6-R2-Deployment.ps1` with the signed candidate, receipt SHA-256 and connected Sony ADB serial. If the server already runs R2, pass its receipt image ID as `-PreparedPiImage`. The verifier accepts standard and SDK-scoped certificate labels in Windows PowerShell 5.1.
2. Preserve the actual live R6 image ID, its Compose override and installed collector files/configuration in private rollback evidence. Verify the R6-R1 APK and already archived R5 recovery instead of repeating their backups. Keep the existing production project, token mount, data volume, local publication and device-bound VPN proxy. Verify any new checkpoint against live state before using it.
3. Use the isolated ARM64 image ID in the receipt or an independently verified image of the exact candidate context. Apply the new image/reference and build path with the same live Compose project, existing environment and existing snapshot mount. Use `docker compose --project-directory ... --env-file ... -p ... -f ... -f ...` with the paths discovered from the live labels. Compare rendered service environment names/values, mounts and port bindings privately before activation. No image pull or rebuild is necessary if the receipt image is present. Docker 20.10 accepts the candidate's separate COPY and chmod.
4. Preserve the verified R6 collector preimage before installing the R2 collector at the existing service path. Keep the service sandbox, current private config and timer. Verify readiness, authenticated status, fresh host snapshot and image before the in-place Android upgrade. Then verify Android version, checksum, preserved settings and live links.
5. If rollback is separately approved, restore the recorded R6 image/project override and collector preimage and verify the fresh snapshot. The exact signed R6-R1 APK is the Android rollback. Use an in-place downgrade only if supported with the existing data. A rejected downgrade leaves the package and data in place for review.

The collector observes the effective kernel mount ID and filesystem type before checking an optional sample. A missing sample is Not monitored. An operator can optionally configure the device label, LAN address and library location in private `/etc/screensaver-health.conf` via `SSVP_HEALTH_STORAGE_LABEL`, `SSVP_HEALTH_LAN_ADDRESS` and `SSVP_HEALTH_LIBRARY_LOCATION`. Capacity measurement is opt-in via `SSVP_HEALTH_STORAGE_CAPACITY=1`, because filesystem statistics can wait on a remote server. Existing service timeout bounds collector execution. The authenticated status sanitizes display fields and exposes no sentinel, credentials, container IDs, or broad host access. Individual Immich containers have no approved safe probe in the current installation. TV and preparation API checks are independent of those rows. [Linux O_PATH behavior](https://man7.org/linux/man-pages/man2/open.2.html) · [Linux effective mount ID](https://man7.org/linux/man-pages/man5/proc_pid_fdinfo.5.html)

Open Settings on the authorized connected device for acceptance.

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb devices
$serial = Read-Host 'Enter the authorized Sony ADB serial'
& $adb -s $serial shell am start -n ca.thedavisons.screensaver/.MainActivity
```

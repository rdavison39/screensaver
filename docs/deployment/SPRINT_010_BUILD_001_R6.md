# Sprint 010 R6 compatibility and recovery

Android 2.10.0-dev1-r6 (41), signed with the existing development certificate. R5 is the rollback baseline. Keep its installed APK, external app-data backup, service image, app volume, VPN socket files and deployment receipt protected. The live R5 service configuration needs a private rollback capture before an approved R6 installation. This stage reused the verified R5 source archive and installation evidence.

## Secure setup

The TV keeps a single saved endpoint/key pair in its existing excluded Immich preferences. The legacy R5 pair remains readable. The old HTTP acknowledgement has no trust effect. The app sends a candidate pair to its chosen endpoint for an authenticated check before saving it atomically. Cancel leaves the saved pair available. The access key remains masked.

HTTPS uses the platform hostname and certificate checks. HTTP is accepted only if the OS identifies WireGuard as owner of the actual VPN network, the address is covered by its routes, DNS servers are routed inside the VPN for named endpoints, and the connected socket is rechecked before request headers are sent. Redirects, automatic reconnect within the same call and proxy fallback for HTTP are disabled. Each subsequent operation re-evaluates its route. Android 10 has no public capability-owner API, and later Android releases can redact the VPN owner UID for ordinary clients. Those cases require a valid HTTPS endpoint. An always-on setting, VPN icon or private address alone gives no permission to send credentials. A working VPN reverse proxy can expose HTTPS privately with hostname-valid trust. The R5 HTTP-only route on the Sony Android 10 TV is an explicit pre-install compatibility gate. [Android network ownership documentation](https://developer.android.com/reference/android/net/NetworkCapabilities#getOwnerUid())

The debug-only private import stages a small JSON file written by the authorized ADB host into the app's own no-backup directory. Its top-level fields are `endpoint` and `token`. Enter the values in a protected file on the trusted workstation using the owner's secret workflow. Do not put the key into shell command arguments, shared storage, logs or clipboard. The app only reads this one file for two minutes after transfer, consumes it, and still requires explicit Save after authenticated validation. The command below streams bytes via stdin through Python, without printing the contents. Use only in the separately approved provisioning window.

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb devices
$serial = Read-Host 'Enter the already connected and authorized TV serial'
$privateFile = Read-Host 'Enter the path of the protected setup JSON'
python -c "import pathlib,shlex,subprocess,sys; data=pathlib.Path(sys.argv[3]).read_bytes(); assert len(data)<=4096; command='mkdir -p no_backup && umask 077 && cat > no_backup/video-prep-setup.json'; subprocess.run([sys.argv[1],'-s',sys.argv[2],'shell','-T','run-as ca.thedavisons.screensaver sh -c '+shlex.quote(command)],input=data,check=True)" $adb $serial $privateFile
```

Open settings on the selected ADB device, then use Video playback, Set up preparation service, Import private setup and Save endpoint and key.

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb devices
$serial = Read-Host 'Enter the already connected and authorized TV serial'
& $adb -s $serial shell am start -n ca.thedavisons.screensaver/.MainActivity
```

## Video handoff and prefetch

Photo-to-video and consecutive video presentation use a composed outgoing layer. The video clock starts after the ready first-frame fade is committed. The prior video decoder pauses, captures its composed last frame from TextureView or PixelCopy, then releases. The retained display stays while the next item loads. Fade-out starts only after the next bitmap or video frame is ready. If the outgoing SurfaceView buffer cannot be copied by the platform, the prepared selected backdrop is the fallback. Explicit navigation uses an immediate texture snapshot when possible and a selected backdrop for stationary output. This is a device-specific visual limitation and needs owner review. Existing photo timing supplies transition duration and directional/zoom style. The single decoder and muted audio path are retained.

One prepared upcoming video can be downloaded during current continuous or suite playback. Mixed playback additionally warms an upcoming selection during short-cadence video playback and uses existing photo lookahead for longer cadences. A failed or cancelled warm request releases its data. The existing conversion job deadline and resource caps are retained. Measure cold versus warmed wait on Bravia with actual media.

## Installation and rollback

Review and approve the Android 10 secure transport path, then capture the existing private Pi deployment receipt and rollback configuration. Build or verify the independent service image first, using the supplied source and existing project boundary after separate authorization. The R6 Dockerfile normalizes Python source permissions to 0644 on COPY. Keep the VPN-only listener and private reverse proxy configuration under owner control. The optional host snapshot is a separate service with a read-only mount in the container. See `VideoPrep/R6_HEALTH.md`.

Install a verified signed APK in place, with no application-data reset. For rollback stop only the approved R6 service, restore the recorded R5 image and its private environment, and use the exact R5 APK and signer in an authorized debug downgrade attempt. If Android refuses the downgrade, preserve data and stop. R6 saves use a separate atomic profile key. If that profile replaced the legacy pair, R5 rollback may need the saved private R5 connection pair to restore preparation. No service or device modification is part of development verification.

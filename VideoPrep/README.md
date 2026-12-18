# ScreenSaver video preparation service

Candidate version 2.10.0-dev1-r6-r7. The service uses an independent Docker Compose project and data volume. The Android app uses the existing scoped Immich discovery. It sends its existing restricted Immich key to the configured preparation endpoint when preparing its selected asset. The service forwards that key to a single operator-configured Immich origin on the original asset endpoint. Original playback preparation requires Immich Asset Download permission. The app retains its existing Asset View fallback for eligible compatible MP4 sources when preparation is unavailable.

## Runtime contract

- Requests require a per-install Bearer key. Original jobs additionally use the existing client Immich key and a canonical UUID. Synthetic cases use service authentication alone. Polls, downloads and release are bound to the same credential and opaque job reference.
- The service rejects origin credentials, arbitrary client URLs or paths, redirected Range requests and invalid partial responses. FFmpeg reads a loopback-only relay with a fixed path and a small validated container allowlist. Original media is streamed in bounded byte ranges. The service never mounts or writes the originals.
- One FFmpeg job runs at a time with two threads and lowered process priority on systems with `nice`. The proposed defaults are 40 seconds per job, 64 MiB and 320 reads per input, 100 MB total output budget, 30 MB per clip and 350 KB per poster. At most two unclaimed ready items or three total items, including the claimed item, are retained. Releases and expired leases clean the app spool. Claims and live file transfers protect their files until release, completed transfer or bounded timeout.
- The server probes originals before keeping H.264 progressive MP4 direct. Other candidates use a muted H.264 yuv420p MP4 with normalized pixels, square samples, 30 fps, and 1280/720 axis limits. MTS uses a coarse seek approximately five seconds early, then an accurate offset and one bounded retry. Audio, subtitle, chapter and source metadata are removed from normalized clips. A static selected-segment JPEG accompanies playback where available.
- Android fully downloads a normalized clip with a known length before opening its single decoder. It releases the server lease after the download and deletes the Android cache file after use. Ordinary photo playback continues during preparation. The app uses the shared compressed Gaussian-style photo blur on the selected still and fills the backdrop.
- Transport uses HTTPS at a trusted local reverse proxy or plain HTTP through an encrypted VPN when the app's VPN option is explicitly enabled. Keep the private bearer outside Git and access logs. Bind to a specific intended private interface if publishing beyond loopback. Public port forwarding is outside this deployment.

## Host verification

```powershell
Clear-Host
$env:PYTHONDONTWRITEBYTECODE = '1'
python -m unittest discover -s VideoPrep -v
```

The host tests require FFmpeg, FFprobe and Python. They generate generic footage in a temporary directory. No live library is read. For reproducible test counts with archived synthetic originals, set `SSVP_TEST_FIXTURES` to the path containing the immutable fixture manifest. The verified candidate archive contains the exact synthetic fixture bytes. Independently generated versions can have different encoded hashes across FFmpeg builds.

## Docker staging and rollback plan

Use these commands only in the separately authorized installation session. Use an independent directory with the archived service source, the same project identifier for upgrade and rollback, and a private environment file. Set `SSVP_IMMICH_ORIGIN` to the approved Immich base without query parameters or credentials. Set `SSVP_TOKEN_PATH` to a protected local file containing a random token of at least 24 characters. Make the file readable by the container's UID 10001 through the host's permissions or the deployment secret mechanism. Supply that token separately in the TV app. Defaults publish loopback port 8787. A reverse proxy or a deliberate private VPN binding can make it reachable to the TV.

```sh
docker compose -p screensaver-video-prep build
docker compose -p screensaver-video-prep run --rm --no-deps video-prep python fixtures.py /data/fixtures
docker compose -p screensaver-video-prep up -d
docker compose -p screensaver-video-prep ps
curl --fail http://127.0.0.1:8787/readyz
```

Use a versioned image tag and preserve the previous image, Compose file, app data and private environment. Buildx can target `linux/arm64,linux/amd64`; verify and run on the real target before release. The example runs as an unprivileged user with a read-only root filesystem. Perform image builds and runtime checks on a host with Docker available. The official Compose reference describes host binding and multi-platform builds. [Docker Compose networking](https://docs.docker.com/compose/how-tos/networking) Â· [Docker multi-platform builds](https://docs.docker.com/build/building/multi-platform/)

To take the preparation service offline, run `docker compose -p screensaver-video-prep stop video-prep`. Restore its prior image/configuration and run `up -d` for service rollback. Keep the volume for evidence and fixture reuse. These operations address only this project's service. Immich configuration, networks and other services stay under their existing administration.

After service health and independently approved installation, confirm the expected APK hash and signer locally. Install R5 in place and retain the settings. For R4 rollback use the exact preserved R4 APK with the matching signer and a separately authorized debuggable downgrade. If Android rejects the downgrade, stop and preserve app data.

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb devices
$serial = Read-Host 'Enter the already connected and authorized Bravia ADB serial'
$verifiedApk = Read-Host 'Enter the full path to the verified R5 APK'
& $adb -s $serial install -r $verifiedApk
```

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb devices
$serial = Read-Host 'Enter the already connected and authorized Bravia ADB serial'
$r4Apk = Read-Host 'Enter the full path to the verified R4 rollback APK'
& $adb -s $serial install -r -d $r4Apk
```

Open ScreenSaver settings on the selected ADB device.

```powershell
Clear-Host
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb devices
$serial = Read-Host 'Enter the already connected Bravia ADB serial'
& $adb -s $serial shell am start -n ca.thedavisons.screensaver/.MainActivity
```

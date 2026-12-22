# FOR-NEXT-SPRINT

> Historical handover (SPRINT_004 baseline, December 2026). The installed and owner-accepted
> operational release is now R6-R14 (55) `2.10.4-r6-r14` — see `docs/testing/R6_R14_55_RELEASE.md`
> and `working_files/CURRENT_STATUS.md`. No new sprint or build is implied by this file.

## CURRENT HANDOVER - SPRINT_004

Prepared December 1, 2026.

Development is paused at accepted BUILD_001C.
Application version: 2.4.3 / 24.
Full host regression: 48 passed across 13 suites.
Sony Bravia deployment and owner visual acceptance passed.

Proposed release tag: SPRINT_004_BUILD_001C-complete.
Verify the actual commit, tag and remote publication
when resuming. Sprint 004 is not complete.

### Next development session

Read AGENTS.md, current architecture, Sprint 004
requirements and the latest acceptance record.

Verify Git status, current version and television endpoint.
Do not repeat completed development unnecessarily.

### Proposed BUILD_002 scope

- Picture frame enabled/disabled.
- Frame materials: walnut, oak, white and gold.
- Adjustable frame thickness.
- Four background styles:
  1. Enlarged Gaussian-blurred photograph.
  2. Traditional cream matting.
  3. Adaptive dominant colour.
  4. Adaptive gradient.
- Adjustable blur strength.
- Adjustable background brightness.
- Optional photograph shadow.
- Live configuration preview.
- Preserve existing photo motion, companion composition,
  aspect ratios, transitions and slideshow behavior.
- Preserve settings compatibility.

Confirm detailed requirements and obtain approval before
implementation. No BUILD_002 implementation is authorized
by this handover.

### Development workflow

Continue using ZIP source packages and PowerShell without
Codex unless the owner changes this preference.

Use targeted tests for routine changes and full regression
for major changes and release acceptance.

Retain memory safeguards and automatic clipboard output.
Provide complete scripts beginning with Clear-Host.

### Recovery

- Repository: C:\Rons Documents\Rons Personal Stuff\gitRepos\repo-programs\screenSaver
- Accepted APK: Downloads\ScreenSaver_2.4.3_BUILD_001C.apk
- Sony Bravia: 192.168.0.38:5555
- Package: ca.thedavisons.screensaver
- Settings activity: .MainActivity

See docs/testing/SPRINT_004_BUILD_001C_ACCEPTANCE.md
for checksum, test results and acceptance limitations.

Outstanding Sprint 003 physical acceptance checks remain
open. NASWatchdog is separate and unchanged.

---

# Historical Sprint 003 handover

The following material is retained for historical context.
Where it conflicts with the current Sprint 004 handover,
the current handover takes precedence.

# FOR-NEXT-SPRINT

## 1. Purpose and project status

Handover prepared December 1, 2026. ScreenSaver Sprint 3 is approaching closure. No BUILD_007 or next sprint scope has been approved. Resume by reading this file, AGENTS.md, the current architecture, requirements and acceptance records. Verify the actual repository state before changing anything.

Repository: `C:\Rons Documents\Rons Personal Stuff\gitRepos\repo-programs\screenSaver`

Last confirmed checkpoint: `f008f44`, tag `SPRINT_003_BUILD_006A-checkpoint`, version 2.3.0 (19). BUILD_006B, version 2.3.1 (20), is software-complete; physical deployment remains unverified. Owner intends to stop active development after closeout, with extended acceptance deferred. The proposed tag is `SPRINT_003-complete`; verify its existence and remote publication rather than assuming them.

## 2. Sprint 3 build history

| Build | Version | Scope |
|---|---|---|
| 001 | 1.8 baseline | Photo repetition investigation and development rules |
| 002 | 1.9 | Complete Immich pagination and deduplication |
| 003 | 2.0 | Persistent shuffle without replacement |
| 003A–003D | 2.0.1–2.0.4 | Loading, prefetch, aspect ratios, transitions |
| 004 | 2.1.0 | Selected albums, all photos, photos containing people |
| 004A | 2.1.1 | Fresh inventory reuse and refresh feedback |
| 005 | 2.2.0 | Persistent photo cache, offline playback and recovery |
| 006 | 2.3.0 | Security, integration and acceptance |
| 006B | 2.3.1 | Launcher banner/icon, naming and persistent authenticated contact history |

Known checkpoints: 003D `93c115d`; 004A `e40d8fe`; 005 `0338356`; 006A `f008f44`. Verify tags and final history locally.

## 3. Environment and deployment

- Android TV Kotlin application: `ca.thedavisons.screensaver`.
- Settings activity: `.MainActivity`; screensaver service: `.MyDreamService`.
- Physical Sony Bravia: BRAVIA_4K_UR2, Android 10 / SDK 29, last ADB endpoint `192.168.0.38:5555`.
- Immich v3.4.2 on Raspberry Pi 5, last endpoint `http://192.168.0.115:2283`; SSH alias `RaspberryPi-Home`.
- Emulator: Television_1080p; use brief smoke tests only where needed.
- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`.
- Original TV v1.8 APK preserved under `Downloads/ScreenSaver-Bravia-v1.8-Backup/base.apk`; this is not an application data backup or a guaranteed downgrade path.
- Use in-place upgrades (`adb install -r`) with compatible signing and increasing versionCode. Never uninstall or clear data as a routine upgrade step.
- Never commit API keys, credentials, signing secrets, or personal photographs. Replace the exposed development API key before final production acceptance; verify replacement before revoking old key. Key changes may create a separate inventory/cache/shuffle identity.

## 4. Architecture and behavior to preserve

- Native Immich metadata search with cursor pagination and deduplication; people mode includes ungrouped detected faces. Automatic modes exclude offline, trashed and non-timeline assets and videos.
- Three sources: selected albums, all photos, photos containing people. Preserve existing configurations on upgrade.
- Transactional local inventory; retain previous complete inventory on failed refresh. Default refresh 60 minutes, manual refresh and source-specific freshness.
- Persistent shuffle without replacement, including successfully displayed companion photographs. Do not consume failed loads; preserve fixed order and independent preview behavior.
- Bounded prefetch and persistent playback-quality photo cache (100 photos / 250,000,000 bytes). Offline playback uses eligible cached photographs only; distinguish offline subset repeats from normal shuffle progress. Automatic recovery with bounded retry.
- Preserve aspect ratio, transitions, side-by-side layout, display timing, credential masking and sanitized diagnostics.
- Keep networking, decoding and substantial disk work off the UI thread. Preserve identity isolation and avoid unnecessary inventory reloads.

## 5. Verified acceptance evidence and limits

BUILD_006A host regression: reported 37 tests passed; APK and instrumentation APK packaged. Android instrumentation execution remained deferred.

Physical TV version 2.3.0 (19) was installed and authenticated successfully. People inventory was 47,304; earlier all-photo count was 69,712. Counts are historical, not permanent targets. Owner approved appearance, proportions, transitions, variety and side-by-side playback. Steady intervals approximately 10.004 seconds with 10-second setting. Observed 121 prefetch hits and zero misses in a retained log sample.

Approximately 50 minutes of playback observed in one process. PSS measurements 188.5, 287.7, 228.9 and 236.1 MiB; reclamation observed, but long-term leak freedom not proven. Available TV storage approximately 1.3 GB after cleanup.

After process restart: 47,304 eligible photos; 100 stored and eligible cached photos; 34,976,460 bytes persistent cache; shuffle cycle 1, 362 displayed and 46,942 remaining. Inventory/cache/nonzero shuffle state retained; exact before/after shuffle continuity not established.

## 6. Outstanding work / deferred acceptance

These are not automatically requirements for a new sprint. Review owner priorities and actual BUILD_006B completion report first.

- [x] BUILD_006B software implementation and reported host tests complete; release metadata recorded.
- [ ] Verify approved 320 x 180 TV banner and matching icon on Bravia; consistent name `Ron's ScreenSaver`.
- [ ] Verify in-place upgrade preserves settings, inventory, cache and shuffle.
- [ ] Verify diagnostic server communication timestamp reflects real network success, not local cache hits; keep inventory timestamp independent. The process-local timestamp loss was corrected in BUILD_006B; actual TV restart verification remains pending.
- [ ] Verify scheduled refresh, manual feedback, failed refresh retention and source-specific freshness.
- [ ] Verify offline playback, offline startup, automatic recovery and cache replenishment with a scoped outage that does not disrupt other Pi services.
- [ ] Verify TV reboot persistence, exact shuffle continuity, source switching, selected albums and fixed order as applicable.
- [ ] Verify diagnostic export contains no secrets; rotate exposed development API key.
- [ ] Verify cache byte-limit behavior, extended playback and normal automatic activation/exit as needed.
- [ ] Investigate reported orientation anomaly only with affected asset evidence; no speculative transform changes. Synthetic Android orientation tests were compiled but not executed.
- [ ] Check Sony 15-minute no-signal shutdown setting. Android last sleep reason was timeout, standard sleep timeout disabled; exact cause not established. Do not add wake locks or power overrides without approval.

## 7. Related infrastructure: NASWatchdog

Separate module in this repository; do not confuse with ScreenSaver build numbering. Last known NASWatchdog checkpoint `e15544489d22f7c2d5ecfefce6115c858f77568d`, builds 001–003, deployed v0.3.0. Automatic NAS/Immich recovery verified in controlled stop, Pi reboot, NAS reboot and NAS outage tests. Immich server restart policy is `no` to allow watchdog control. Preserve this configuration during upgrades. Future NASWatchdog BUILD_004 (Pi Monitor integration) and BUILD_005 (additional shares) are separate pending ideas, not approved ScreenSaver work. Do not modify Backup Manager from this project.

## 8. Development practices

Read AGENTS.md first. Obtain owner approval for scope, UI changes, removals, physical deployment, commits and pushes. Preserve unrelated work. Use version-controlled build requirements and explicit version/build identity. Use targeted tests for routine changes, full regression for major changes and final acceptance. Keep emulator smoke tests to roughly 2–3 minutes where practical; shut down afterward. Use physical Bravia for extended playback. Record unperformed tests as deferred, not passed. Begin PowerShell blocks with `Clear-Host`. When asking the owner to use settings, provide a separate command to open MainActivity.

## 9. Resume commands (Windows PowerShell)

```powershell
Clear-Host
Set-Location 'C:\Rons Documents\Rons Personal Stuff\gitRepos\repo-programs\screenSaver'
git status --short --branch
git log -8 --oneline --decorate
git tag --list 'SPRINT_003*'
Get-Content .\AGENTS.md
Get-Content .\FOR-NEXT-SPRINT.md
```

Build and host tests when appropriate:

```powershell
Clear-Host
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain
```

Open settings (verify TV endpoint first):

```powershell
Clear-Host
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
$tv = '192.168.0.38:5555'
& $adb -s $tv shell am start -n ca.thedavisons.screensaver/.MainActivity
```

## 10. Closeout record — December 1, 2026 audit

- Final software version/build: 2.3.1 / 20.
- APK: `app/build/outputs/apk/debug/app-debug.apk`; 21,106,717 bytes; December 1, 2026 13:16:49 EST (reported local file timestamp).
- SHA-256: `F848D5A5AE26852BFFFB2E45B4582C73560B8041CBA0E2CA5DC8F725A71842C8` (owner-generated audit; APK bytes not supplied for independent hashing).
- BUILD_006B: 21 baseline host tests passed; final targeted run 38 passed, zero failed/skipped; Android storage and failed-connection tests compiled, not executed. No compiler warnings reported. See [build record](docs/requirements/SPRINT_003_BUILD_006B.md).
- Last verified physical version: 2.3.0 / 19. Build 20 deployment and focused physical checks not yet evidenced.
- Last audited HEAD: `f008f44`; BUILD_006B changes and artwork uncommitted. Proposed annotated tag: `SPRINT_003-complete`. Resolve the actual final commit using `git rev-parse SPRINT_003-complete` after creation; verify remote publication separately.
- Owner agreed to conclude active development; full physical acceptance is not claimed. No BUILD_007 authorized.

## 11. Documentation and recovery map

- [README](README.md), [development rules](AGENTS.md), [architecture](docs/architecture/CURRENT_ARCHITECTURE.md), [installation and rollback](docs/deployment/SONY_BRAVIA_INSTALLATION.md), [acceptance checklist](docs/testing/SPRINT_003_BUILD_006_ACCEPTANCE.md).
- `docs/requirements/` contains all Sprint 3 build records; `docs/investigations/` contains repetition and pagination evidence. `docs/immich/` is historical migration planning, not the current API contract.
- Historical toolchain recorded in architecture: Gradle 9.4.1, AGP 9.2.0, JDK 21, compile SDK 36.1, target 36, minimum 24. Verify current Gradle files before rebuilding. Kotlin source and resources are under `app/src/main`, host tests under `app/src/test`, device tests under `app/src/androidTest`.
- Preserve the final APK and compatible signing material privately, separately from Git. A source checkout alone does not guarantee an identical signed APK or byte-for-byte reproducibility. Preserve build 19 APK if available; otherwise rebuild from its checkpoint with compatible signer. Never commit signing secrets.
- NASWatchdog: [README](NASWatchdog/README.md), [production checkpoint](NASWatchdog/docs/BUILD_003_RESULTS.md), [operations and rollback](NASWatchdog/docs/BUILD_003_OPERATIONS.md). No NASWatchdog changes authorized in this closeout.
- Before future work verify Immich version and API behavior, NAS availability, TV endpoint, credentials and actual installed version. Review deferred checks with owner before choosing next scope.

## 12. Final Git checklist

- Review exact staged paths and content locally for secrets, unrelated files and generated outputs. Preserve approved artwork and source/tests/docs.
- Verify APK checksum, `git diff --cached --check`, and owner-approved physical result or explicit deferral.
- Commit approved changes; create annotated `SPRINT_003-complete` tag only with approval; push branch and tag only with approval; verify clean tree and remote refs. Tag denotes development closeout, not full physical acceptance.
- No new development is authorized by this handover.

## Sprint 5 integrated candidate — 2.5.0 (25)
Remote feasibility BUILD_001 passed on the Bravia per owner; BUILD_002 source candidate covers approved playback interaction, history, metadata, menus and separate Pi photo mail service. See `docs/requirements/SPRINT_005_BUILD_002.md` and `docs/testing/SPRINT_005_BUILD_002_ACCEPTANCE.md`. Android host build, live mail/metadata and physical acceptance remain pending; keep 2.4.3 rollback. Do not commit, push, install or deploy without owner approval. Recipient addresses and credentials are separate private configuration, not tracked source.

## Sprint 5 BUILD_003 candidate — 2.5.1 (26)
Owner reported all 13 BUILD_002 physical checklist items passed; 56 host tests passed. BUILD_003 combines 20-display history, divider fix and email commissioning. See requirements and acceptance records. Do not commit/push/deploy without approval.

### SPRINT_005_BUILD_003A
Photo mail transport follow-up; see docs/requirements/SPRINT_005_BUILD_003A.md. Android compilation and actual delivery still pending.

## Sprint 5 final functional acceptance — December 3, 2026
- Accepted Android version 2.5.2 / 27 (BUILD_003A). Final host regression: 63 tests, 0 failures/errors/skips; 15 suites. BUILD_002: 56 passed; BUILD_003: 61 passed. Python mail tests: 12 passed, including the trace-enabled server.
- Owner confirmed all 13 BUILD_002 TV checks, then reported all final BUILD_003A functional checks work. Actual photo mail: HTTP 200, Pi recorded Gmail accepted 1 of 1, owner confirmed inbox receipt. Test email also received. Fine-grained edge cases not individually evidenced.
- APK: ScreenSaver-2.5.2-BUILD003A-20261203-092120.apk, 21,155,933 bytes, local build timestamp December 3 09:24:49 EST. Reported SHA-256 BA9D1AE16AEF1CE471487DC812B3A602825B1EB7F411A110BFBBC108CB206CB7. Keep APK and signing material privately outside Git.
- Memory snapshot: 227487 KiB app PSS, 662016 KiB system available, swap free zero (app swap PSS 48 KiB). Earlier process reported history trimmed to six. Current dream bound and running. Extended memory stability not established; observe during normal use.
- Pi: isolated screensaver-mail.service with local private configuration; trace-enabled server reconciled with source. Do not commit recipients, credentials, tokens, private keys, certificate or request database. SMTP and original attachment delivery confirmed. Keep private config and state in protected backups.
- Corrected trace collector at PhotoMailer/Collect-MailTrace.ps1 (relative journal time without embedded spaces); Windows execution not yet verified. No APK code change for closeout.
- Proposed tag SPRINT_005-complete after owner authorization. No new sprint authorized. See docs/testing/SPRINT_005_FINAL_ACCEPTANCE.md for evidence and deferred tests.

## Sprint 006 BUILD_001 candidate

Version 2.6.0-dev1 (28), based on the accepted 2.5.2/27 commit. Candidate work is isolated in Downloads. See the BUILD_001 requirements, acceptance record and standalone development report. Review and accept BUILD_001 before any BUILD_002 quality work. Physical TV and complete integrated acceptance belong to BUILD_003. Do not install, publish or commit this candidate without separate approval.

## Sprint 6 BUILD_003 candidate handover

Smart Rotation only. Owner approved deferral of automatic blur exclusion after three failed calibration approaches; AI experiment 003.2 and BUILD_002 calibration artifacts remain local, holdout untouched. BUILD_003 2.6.0 (29) is an unaccepted candidate until full regression, connected instrumentation and physical Bravia acceptance. See docs/requirements/SPRINT_006_BUILD_003.md and docs/testing/SPRINT_006_BUILD_003_ACCEPTANCE.md. Do not publish or alter production before acceptance.


## SPRINT_007_BUILD_001 candidate
Approved TV settings prototype; isolated native implementation. Sprint 6 physical acceptance and Git closeout remain pending. UI compile and device acceptance pending. Blur exclusion deferred.

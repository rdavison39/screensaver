# Sprint 003 Build 006 Sony Bravia acceptance

Version 2.3.0, build 19. Phase B remains pending. Use the [installation runbook](../deployment/SONY_BRAVIA_INSTALLATION.md) for target-specific ADB, settings and diagnostics. Keep photos and credentials out of shared evidence. Record actual results and update each status to Pass, Fail or Deferred during owner testing.

## Open ScreenSaver settings on the verified TV

Use the same PowerShell session and target serial verified in the installation runbook.

~~~powershell
Clear-Host
& $adb -s $tvSerial shell am start -n ca.thedavisons.screensaver/.MainActivity
~~~

## Installation and configuration

Preconditions for this stage: Authorized TV, platform-tools, a verified target serial, current app and previous same-signer APK. Record existing settings without copying credentials.

| ID | Objective | Instructions | Expected result | Actual result | Status | Evidence / notes |
| --- | --- | --- | --- | --- | --- | --- |
| TV-001 | Identify TV | List ADB devices and check model on the chosen serial | Only intended Sony Bravia is targeted | Pending | Deferred | |
| TV-002 | Verify existing version | Inspect package version and code | Record installed baseline before upgrade | Pending | Deferred | |
| TV-003 | Install upgrade | Follow deployment runbook and use install -r | Upgrade succeeds with application data retained | Pending | Deferred | |
| TV-004 | Verify target version | Inspect package and setup header | Both show 2.3.0 / 19 | Pending | Deferred | |
| TV-005 | Verify settings and albums | Compare settings and selections with baseline notes | Existing values and selected albums survive | Pending | Deferred | |
| TV-006 | Check masking | Open settings and navigate to the key | Complete key is masked by default | Pending | Deferred | |
| TV-007 | Check reveal and reset | Use Show, Hide, then reveal and leave/reopen settings | Reveal is deliberate, Hide and reentry mask, key value stays intact | Pending | Deferred | |
| TV-008 | Navigate with remote | Traverse inputs, buttons and dialogs using D-pad and Back | All controls can be reached and focus is visible | Pending | Deferred | |
| TV-009 | Test connectivity | Use Test Connection with retained settings | Authenticated success is shown without printing secrets | Pending | Deferred | |
| TV-010 | Replace old credential | Owner creates replacement in Immich, saves it and tests discovery before revoking the old key | New credential works; new identity starts its own inventory/cache/shuffle; old key revoked only after verification | Pending | Deferred | |

## Sources and playback

Preconditions for this stage: Working server authentication, representative albums, normal display interval and a mix of portrait and landscape assets.

| ID | Objective | Instructions | Expected result | Actual result | Status | Evidence / notes |
| --- | --- | --- | --- | --- | --- | --- |
| TV-011 | Selected Albums | Choose selected albums and start dream | Only eligible album photos display | Pending | Deferred | |
| TV-012 | All Photographs | Switch source and refresh | Eligible library photos display | Pending | Deferred | |
| TV-013 | People source | Switch source and include a known ungrouped detected face | People mode includes that eligible asset | Pending | Deferred | |
| TV-014 | Compare eligible counts | Compare settings counts to current Immich filters | Current counts are consistent with the selected filters | Pending | Deferred | |
| TV-015 | Check source isolation | Switch between modes with distinct assets and different cached contents | Photos are eligible for the active source only | Pending | Deferred | |
| TV-016 | Check shuffle | Record progress and visually track a small inventory through a cycle | No avoidable repeats before cycle rollover | Pending | Deferred | |
| TV-017 | Check fixed order | Disable shuffle and watch a known series | Photos follow inventory order | Pending | Deferred | |
| TV-018 | Check interval | Time consecutive settled frames | Cadence matches configured setting within transition/loading variation | Pending | Deferred | |
| TV-019 | Check layouts | Observe landscape, portrait and a suitable companion pair | Single and compatible companion layouts display | Pending | Deferred | |
| TV-020 | Check aspect ratio | Compare proportions and edges against Immich | No unintended stretching or cropping | Pending | Deferred | |
| TV-021 | Check motion and transitions | Observe each configured transition and photo motion | Transitions and motion appear smooth | Pending | Deferred | |
| TV-022 | Investigate orientation | Record private evidence and compare the matching Immich preview and original | Correctly oriented assets stay correct; anomalies captured for investigation | Pending | Deferred | |

## Persistent inventory and refresh

Preconditions for this stage: Populate source inventories. Record timestamps and save the normal refresh interval before temporarily shortening it.

| ID | Objective | Instructions | Expected result | Actual result | Status | Evidence / notes |
| --- | --- | --- | --- | --- | --- | --- |
| TV-023 | Check saved startup | Restart app process and start dream with saved inventory | Usable inventory restores quickly | Pending | Deferred | |
| TV-024 | Check fresh inventory | Restart before refresh interval elapses | No unnecessary full inventory request | Pending | Deferred | |
| TV-025 | Check scheduled refresh | Use shortest refresh setting and wait until due | Timestamp advances after a successful background refresh | Pending | Deferred | |
| TV-026 | Check playback during refresh | Watch frames while refresh runs | Playback continues | Pending | Deferred | |
| TV-027 | Check per-source timestamps | Refresh one source and inspect timestamps for each mode | Other sources retain independent timestamps | Pending | Deferred | |
| TV-028 | Check manual refresh | Select Refresh photo inventory now | Progress then completed count appears | Pending | Deferred | |
| TV-029 | Check failed refresh feedback | With the scoped outage procedure ready, request a manual refresh while unreachable | Understandable failure feedback appears | Pending | Deferred | |
| TV-030 | Check inventory retention | Compare saved counts/timestamp after failure and restore interval | Last valid snapshot remains intact | Pending | Deferred | |

## Persistent cache

Preconditions for this stage: Use an eligible source with enough distinct photographs and working connectivity; record initial inventory, shuffle and settings.

| ID | Objective | Instructions | Expected result | Actual result | Status | Evidence / notes |
| --- | --- | --- | --- | --- | --- | --- |
| TV-031 | Check automatic cache fill | Watch playback and inspect cache diagnostics periodically | Eligible cache count grows | Pending | Deferred | |
| TV-032 | Time cache fill | Record elapsed time for sampled counts and representative steady state | Measured observations recorded; result depends on playback mix | Pending | Deferred | |
| TV-033 | Check count cap | Play until enough distinct images have been requested | Cache holds at most 100 photos | Pending | Deferred | |
| TV-034 | Check byte cap | Inspect storage diagnostics during and after fill | Published cache storage stays at or below 250 MB | Pending | Deferred | |
| TV-035 | Check process restart | Restart app and inspect existing cached count | Cached entries survive | Pending | Deferred | |
| TV-036 | Check television restart | Restart TV and inspect counts before new playback | Previously saved cache remains available | Pending | Deferred | |
| TV-037 | Check cache scope | Switch to a different populated source | Cache eligibility reflects only active inventory | Pending | Deferred | |
| TV-038 | Check clear confirmation | Cancel first, then confirm cache clear | Cancel preserves files; confirm clears photos | Pending | Deferred | |
| TV-039 | Check retained data | Compare earlier inventory, shuffle and settings after clear | Inventory, history and settings are preserved | Pending | Deferred | |
| TV-040 | Check replenishment | Start online playback after clear | Cache grows again | Pending | Deferred | |

## Offline playback and recovery

Preconditions for this stage: Select a populated source. Prepare and record a television-scoped outage and its exact inverse first. Preserve server, NAS, watchdog and other clients.

| ID | Objective | Instructions | Expected result | Actual result | Status | Evidence / notes |
| --- | --- | --- | --- | --- | --- | --- |
| TV-041 | Prepare source | Record saved inventory, cache counts, shuffle cycle and baseline diagnostics | Enough eligible photos are cached | Pending | Deferred | |
| TV-042 | Simulate outage | Use the preplanned reversible TV-only network restriction | Immich is unreachable from the TV | Pending | Deferred | |
| TV-043 | Check cached playback | Keep dream running during outage | Eligible cache frames continue | Pending | Deferred | |
| TV-044 | Check status | Inspect settings diagnostics after offline playback | Offline or server-unavailable status is understandable | Pending | Deferred | |
| TV-045 | Check photo isolation | Watch during outage and optionally switch sources | No unrelated or sample photos appear for configured Immich | Pending | Deferred | |
| TV-046 | Check shuffle progress | Compare counters to uniquely displayed cached photos | Only newly displayed eligible photos consume positions | Pending | Deferred | |
| TV-047 | Check repeat accounting | Run past end of eligible cached subset | Repeats do not roll or advance full-library cycle | Pending | Deferred | |
| TV-048 | Check offline companions | Use cached compatible portrait assets | Distinct eligible companion appears when available | Pending | Deferred | |
| TV-049 | Check cold offline startup | Restart app and start dream while isolated | Saved inventory and cache start without server access | Pending | Deferred | |
| TV-050 | Restore connectivity | Apply exact inverse of outage restriction | TV can reach Immich again | Pending | Deferred | |
| TV-051 | Check automatic recovery | Keep dream running after restoring network | Online downloads resume without restart | Pending | Deferred | |
| TV-052 | Check resumed cache fill | Watch cache counts or hits/misses after new online frames | Cache replenishment resumes | Pending | Deferred | |
| TV-053 | Check resumed order | Compare shuffle and fixed-order behavior with recorded baseline | Playback resumes correct sequence and state | Pending | Deferred | |
| TV-054 | Check connected status | Open settings and inspect connection information | Status returns to connected | Pending | Deferred | |
| TV-055 | Check overdue refresh | Keep playback active until overdue refresh succeeds | Source timestamp advances appropriately | Pending | Deferred | |

## Diagnostics and extended reliability

Preconditions for this stage: Restore normal connectivity and retain access to target-specific ADB. Record time, version and settings for comparable measurements.

| ID | Objective | Instructions | Expected result | Actual result | Status | Evidence / notes |
| --- | --- | --- | --- | --- | --- | --- |
| TV-056 | Verify counts | Compare diagnostics with known source and cache results | Inventory, total cache and eligible cache are distinct and plausible | Pending | Deferred | |
| TV-057 | Verify connection and refresh | Compare status, times and result against recent actions | Fields accurately reflect network and refresh activity | Pending | Deferred | |
| TV-058 | Verify shuffle metrics | Compare cycle, used and remaining with recorded draws | Metrics reflect displayed assets and repeat semantics | Pending | Deferred | |
| TV-059 | Export and retrieve | Use the runbook for picker, Downloads or debug ADB | Readable report retrieved from target TV | Pending | Deferred | |
| TV-060 | Check report sanitization | Inspect locally for secret fields and private identifiers; avoid copying real secrets | Report contains no credentials, private URLs or asset identifiers | Pending | Deferred | |
| TV-061 | Measure memory | Capture package meminfo before and after extended playback | Record comparable values and any sustained growth | Pending | Deferred | |
| TV-062 | Measure storage | Record in-app cache bytes and debug storage measurements | Counts and sizes remain bounded where specified | Pending | Deferred | |
| TV-063 | Run extended playback | Observe production-like slideshow for owner-selected duration | Stable normal playback throughout session | Pending | Deferred | |
| TV-064 | Check reliability | Review scoped logs and compare responsiveness across session | No unexpected crash or significant deterioration | Pending | Deferred | |
| TV-065 | Check automatic activation | Leave TV idle past configured system timeout | Selected dream starts automatically | Pending | Deferred | |
| TV-066 | Check normal exit | Use remote to leave dream and return to normal TV use | Dream exits and normal interaction resumes | Pending | Deferred | |
| TV-067 | Check restart persistence | Restart TV and compare versions, settings, inventory, cache and shuffle | Persistence matches previous records | Pending | Deferred | |

## Final acceptance

Preconditions for this stage: All earlier stages completed or reviewed as deferred. Any temporary environmental change has a recorded inverse.

| ID | Objective | Instructions | Expected result | Actual result | Status | Evidence / notes |
| --- | --- | --- | --- | --- | --- | --- |
| TV-068 | Restore settings | Reapply recorded production configuration | Production settings restored | Pending | Deferred | |
| TV-069 | Confirm source | Open settings and check production source and albums | Desired source and selections active | Pending | Deferred | |
| TV-070 | Confirm intervals | Compare display and refresh intervals with production values | Both intervals correct | Pending | Deferred | |
| TV-071 | Confirm default dream | Inspect TV screensaver selection | ScreenSaver is selected | Pending | Deferred | |
| TV-072 | Remove outage setup | Review and remove temporary TV restriction | Normal connectivity and test settings restored | Pending | Deferred | |
| TV-073 | Review limitations | Review every deferred or failed item and defect record | Owner understands outstanding issues | Pending | Deferred | |
| TV-074 | Record owner acceptance | Record explicit owner decision with date and evidence | Acceptance is recorded only after approval | Pending | Deferred | |
| TV-075 | Prepare release checkpoint | Record acceptance summary and propose checkpoint for approval | Release evidence complete; Git changes require separate approval | Pending | Deferred | |

## Owner observations after BUILD_006 installation

The table above preserves the original plan. The owner subsequently verified installation of build 19, retained operation against the People inventory, authentication, activation, transitions, proportions, variety, companion layout and 10-second cadence during about 50 minutes. After a process restart, the inventory, all 100 cached images and nonzero shuffle progress remained present. See the [BUILD_006B evidence](../requirements/SPRINT_003_BUILD_006B.md) for exact counts, memory samples and limitations. Exact shuffle continuity, scheduled and failed refresh, byte-cap saturation, offline and recovery, TV reboot and full acceptance remain pending.

## BUILD_006B focused physical checks

Use the standalone settings command above after owner-approved upgrade.

| ID | Objective and expected result | Status |
| --- | --- | --- |
| TV-006B-01 | Upgrade with the same signer and inspect the launcher. Build 20 displays the approved banner, recognizable icon and Ron's ScreenSaver label after the launcher refreshes. | Deferred |
| TV-006B-02 | Compare build 19 and build 20 settings, DreamService selection, inventory, cache and shuffle before playback. Existing data and selection remain available. | Deferred |
| TV-006B-03 | Record both timestamps, obtain a new network image, then reopen settings after a process restart. Server contact persists separately; the inventory time only changes on a completed refresh and the live status can be Unknown. | Deferred |
| TV-006B-04 | Use eligible cached playback and a scoped outage with recovery. Cache hits and failures leave historical contact unchanged. A new authenticated success can advance it. | Deferred |
| TV-006B-05 | Record TV input and timing during an owner-managed no-signal shutdown comparison. Capture evidence without treating the suspected setting as a confirmed cause. | Deferred |

## Development closeout decision

December 1, 2026: owner intends to conclude active development with BUILD_006B and defer extended acceptance. The focused build 20 upgrade and basic operation checks remain pending at the documentation audit. Preserve the original checklist and recorded build 19 observations. No unperformed check is passed by the proposed development-closeout tag. Record any later physical evidence separately. See [handover](../../FOR-NEXT-SPRINT.md).

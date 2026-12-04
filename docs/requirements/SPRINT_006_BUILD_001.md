# SPRINT_006_BUILD_001 — Smart Photo Rotation

## 1. Authorization

The owner has approved the BUILD_001 requirements, architecture, settings UI, algorithm defaults and acceptance objectives.

Begin actual implementation. General feasibility research is complete.

The approved Sprint 6 roadmap consists of three builds:

- BUILD_001 — Smart Photo Rotation.
- BUILD_002 — Intelligent Photo Quality.
- BUILD_003 — Integrated Release.

Do not create additional numbered builds without approval. Use internal implementation checkpoints as necessary.

## 2. Protected production baseline

Repository:

C:\Rons Documents\Rons Personal Stuff\gitRepos\repo-programs\screenSaver

Accepted production version: 2.5.2 (27).

Production build: SPRINT_005_BUILD_003A.

Commit: 6ca3914871481ff4307e3c6617bf9e151220a439.

Release tag: SPRINT_005-complete.

Local main and GitHub main have been verified as synchronized.

Recovery APK SHA-256:

BA9D1AE16AEF1CE471487DC812B3A602825B1EB7F411A110BFBBC108CB206CB7

The existing Windows debug keystore certificate matches the accepted production APK.

Create an isolated development worktree from the verified production commit. Place it in a clearly identified ScreenSaver development directory under Windows Downloads.

Do not modify the production working tree or main branch.

## 3. Existing investigation evidence

Review the three Sprint 6 investigation reports and supporting experimental files.

In particular, reuse the Investigation_003 hybrid algorithm, anonymous replay dataset and simulation infrastructure where practical.

Do not repeat completed investigations unnecessarily.

The current People-mode inventory contains 47,304 eligible photographs, grouped into approximately 3,254 parent events and 3,817 child groups.

## 4. Approved functional requirements

SR-001: Provide an optional Smart Rotation mode.

SR-002: Group photographs into events using capture time and available geographical information.

SR-003: Reuse existing Immich duplicate group membership.

SR-004: Implement the hybrid selection algorithm from Investigation 003.

SR-005: Allow smaller events to repeat before larger events exhaust their photographs.

SR-006: Improve individual photograph fairness using exposure aging, including child-group and asset-level exposure debt.

SR-007: Provide configurable event cooldown and rolling frequency limits.

SR-008: Avoid recently displayed visual similarity groups.

SR-009: Prefer different events in dual-photo layouts.

SR-010: Persist rotation history across sessions and television restarts.

SR-011: Preserve offline playback and existing cache limits.

SR-012: Support incremental event metadata enrichment where reliable change detection is available.

SR-013: Provide diversity diagnostics.

SR-014: Preserve existing standard shuffle and fixed-order playback.

SR-015: Preserve all accepted Sprint 5 functionality.

SR-016: Never modify Immich photographs or metadata.

SR-017: Maintain smooth playback and efficient memory usage.

SR-018: Do not introduce additional permanent Raspberry Pi services.

## 5. Event grouping

Implement adaptive parent-event grouping using the approved provisional parameters:

- Reliable GPS: 3-hour maximum adjacent capture gap, 1 km radius, 12-hour maximum event duration.
- Missing or unreliable GPS: 2-hour gap and 8-hour maximum duration.
- Child burst group size: up to 40 photographs.
- Preserve parent identity when creating child groups.
- Treat duplicate IDs independently from event membership.
- Handle missing metadata, timezone offsets, inferred dates, midnight boundaries and older scanned photographs conservatively.
- Preserve stable event identity or reconcile membership safely across inventory refreshes.

Do not give large events additional independent selection opportunities merely because they contain multiple child groups.

## 6. Smart Rotation algorithm

Use the Investigation_003 hybrid as the baseline:

- Capped square-root event weighting, with maximum weight 3.
- Prefer unused and least-recently-displayed photographs.
- Apply long-window duplicate-group avoidance.
- Include parent aging and overdue-selection protection.
- Introduce additional individual asset and child-group aging to improve long-term coverage.
- Maintain source/account isolation.
- Use actual successful display as the consumption boundary.
- Do not count unsuccessful loading or prefetch reservations as completed displays.
- Preserve previous/forward navigation without incorrectly advancing automatic rotation.
- Persist compact rotation accounting separately from the existing image-backed display history.

Prefer different parent events and duplicate groups for dual-photo layouts.

Never intentionally pair photographs from the same known duplicate group. If necessary, fall back to a single photograph.

Relax soft constraints deterministically when eligible pools are insufficient. Playback must not stall.

Do not permanently exclude otherwise eligible photographs through weighting or cooldown rules.

## 7. Settings UI

Integrate the new controls into the existing Android TV settings design. Do not unnecessarily redesign unrelated screens.

Provide three mutually exclusive rotation modes:

- Fixed order.
- Standard shuffle.
- Smart Rotation.

Existing installations must retain their previous rotation behavior after upgrade. Smart Rotation is opt-in.

Provide three diversity presets:

Low:
- Four-photo event cooldown.
- Maximum 20 photographs from an event per rolling 100 selections.

Balanced:
- Eight-photo event cooldown.
- Maximum 10 photographs from an event per rolling 100 selections.

High:
- Nineteen-photo event cooldown.
- Maximum five photographs from an event per rolling 100 selections.

All Smart Rotation presets should use the approved hybrid policy unless explicitly documented otherwise.

Default visual similarity avoidance window: 256 photographs.

Provide collapsible advanced settings:

- Event cooldown: 0–40 photographs.
- Maximum same-event photographs per rolling 100 selections: 1–25.
- Similarity avoidance window: 32–512 photographs.
- Restore recommended defaults.

Preserve remote-control navigation, focus visibility, readability and existing preference persistence.

## 8. Diagnostics

Provide a Smart Rotation diagnostics section containing:

- Available eligible photographs.
- Identified parent events.
- Child groups.
- Photos successfully displayed.
- Unique photographs displayed.
- Unique events represented.
- Event coverage percentage.
- Individual photograph repetition rate.
- Different-event dual-display percentage.
- Short- and long-window duplicate-group repetitions.
- Cooldown and constraint overrides.
- Offline fallback counts.
- Inventory refresh status.
- Oldest outstanding event and asset exposure information.

Clearly distinguish simulated results from actual playback measurements.

Provide a bounded diagnostic simulation utility that can reproduce algorithm comparisons without displaying or downloading photographs.

## 9. Performance and architecture

Use the existing Android repository, inventory and scheduler architecture.

Implement additive SQLite migrations and safe rollback-compatible behavior.

Build and publish metadata/event snapshots outside playback-critical processing.

Avoid downloading full EXIF and people metadata on every ordinary refresh.

Use supported Immich APIs only.

Avoid per-photo network requests during selection.

Keep persistent rotation records compact and bounded where appropriate without silently losing fairness state.

Preserve the existing cache limits of 100 photos and 250,000,000 bytes.

Do not introduce bulk image decoding or AI inference on the television.

Measure initialization, grouping, selection and persistence costs using representative fixtures.

## 10. Existing functionality to preserve

- Automatic screensaver launching.
- Picture frames and blurred backgrounds.
- Motion and animation behavior.
- Single and dual-photo layouts.
- Thin vertical separator.
- Remote interaction.
- Pause and resume.
- Previous 20 displays and forward navigation.
- Metadata and information panels.
- Photo emailing and recipient selection.
- Existing credentials and settings.
- All Photos, People and selected-album modes.
- Offline playback.
- Existing fixed-order and standard shuffle behavior.

## 11. Algorithm acceptance objectives

Reproduce the Investigation_003 hybrid baseline using the preserved anonymous inventory.

Evaluate the implemented policy over 100, 1,000, 10,000 and 50,000 selections using the original five seeds.

Approved objectives:

- At least 95% parent-event coverage after 10,000 selections.
- No more than 16.5% individual photo repetitions after 10,000 unconstrained selections; aim below 15%.
- Zero duplicate-group repetitions within 256 slots when feasible.
- Zero same-duplicate dual-photo pairs.
- Aim for at least 60% individual library coverage after 50,000 selections.
- No playback stalls caused by selection constraints.
- No permanent asset starvation under sustained eligible conditions.

The 60% long-term coverage objective is aspirational. Do not sacrifice event diversity excessively or manipulate metrics to meet it.

Report actual results and any unresolved trade-offs.

Test sparse pools, offline pools, actual or realistic orientation restrictions, inventory changes, source switching, restarts and unsuccessful image loads.

## 12. Testing policy

Use risk-based testing.

Run new and directly affected tests during implementation.

Database migrations, persistence, source isolation and playback-policy changes warrant broader targeted regression coverage.

Do not repeatedly run the complete regression suite after every small change.

Full regression and physical television acceptance are scheduled for BUILD_003.

Do not weaken, remove or bypass existing tests to obtain a passing result.

## 13. Development restrictions

- Do not modify the production repository or main branch.
- Do not install an APK on the television.
- Do not change Immich data, configuration or services.
- Do not modify the Raspberry Pi email service.
- Do not initiate additional Immich machine-learning jobs.
- Do not implement blur detection or quality filtering in BUILD_001.
- Do not access or tune against the sealed blur holdout sample.
- Manual photo hiding and restoration remain outside Sprint 6 scope.
- Do not expose or package credentials, private keys, signing keystores or personal photograph data.
- Do not push candidate changes to GitHub.

Compilation may begin at up to 95% laptop RAM utilization. Do not automatically terminate an active build because memory utilization subsequently increases.

## 14. Documentation and release identity

Proposed candidate version:

2.6.0-dev1, versionCode 28.

Identify the candidate visibly as SPRINT_006_BUILD_001.

Maintain:

- Numbered requirements.
- Requirements-to-test traceability.
- Architecture documentation.
- Build identity.
- Automated acceptance evidence.
- Known limitations.
- Next-build handover.

Update documentation within the isolated candidate only.

## 15. Deliverables

Complete BUILD_001 implementation and targeted verification within the isolated worktree.

Produce a source-change ZIP package under Windows Downloads. Include a manifest identifying the production base commit, added/modified files and SHA-256 checksums.

Exclude private data, credentials, temporary caches and unrelated development artifacts.

Save the complete development and verification report to:

$env:USERPROFILE\Downloads\SPRINT_006_BUILD_001_REPORT.txt

Include:

1. Production baseline verification.
2. Isolated workspace location.
3. Implemented requirements.
4. Source changes.
5. Database migration details.
6. Algorithm simulation comparisons.
7. Actual resource measurements.
8. Test counts and results.
9. UI screenshots or other available UI evidence.
10. Unresolved defects and limitations.
11. Exact package locations and checksums.
12. Confirmation that production remains unchanged.
13. Readiness recommendation for BUILD_002.

All PowerShell command blocks must begin with Clear-Host.

Save diagnostic output to Downloads, automatically copy the complete report to the Windows clipboard and display a green confirmation.

## 16. Execution expectations

Proceed through implementation and testing using internal checkpoints without requesting approval for routine development decisions.

Stop only for a genuine blocker, material requirements conflict, unsafe operation or missing authorization.

Do not stop with a progress-only response.

Deliver the implemented candidate, verification evidence and source-change package in the current development assignment.

Do not proceed into BUILD_002 until BUILD_001 has been reviewed and accepted.
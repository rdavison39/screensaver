# Sprint 3 Build 002 requirements

Build 002 is authorized for local implementation and testing. The baseline is ScreenSaver 1.8 (9), commit `6ae373e`. The release target is 1.9 (10) under the existing Android package and preference keys. Follow the [repository development rules](../../AGENTS.md).

## Approved scope

- Recover the local build and test environment with existing dependencies and toolchain, repair the instrumentation package assertion and verify the debug APK.
- Discover complete metadata membership for every selected album. Support legacy embedded membership and the documented Immich v3 search response. Follow explicit pagination, reject malformed, repeated or incomplete results, and honor cancellation. Keep filtering, album iteration and repository ordering behavior.
- Deduplicate by asset ID in the configured server context. Record per-album and global counts. Discovery must avoid fetching image binaries.
- Publish all selected albums as one transaction. Retain the last successful same-source collection on a failure. Accept a confirmed empty result and use bundled fallback. Invalidate old collections when server, key or selected albums change. Prevent obsolete completions and overlapping same-source requests.
- Use bounded retry and background IO. Keep Coil, the picker, settings, timing, transitions, and companion rendering behavior intact.
- Log structured, credential-safe discovery and refresh summaries. Document ADB retrieval and report environment, version, compatibility, test and performance evidence. Exercise at least 10,000 synthetic assets and assess 50,000 where practical.
- Treat TV/server behavior as unverified until observed. Do not mark the build release-ready without successful compilation and required automated tests. No physical deployment, commits, pushes or server/NAS modifications are authorized.

## Acceptance checklist

| ID | Criterion |
| --- | --- |
| AC-01 | Repository baseline verified |
| AC-02 | Permanent development rules recorded |
| AC-03 | Local build and test environment operational |
| AC-04 | Instrumentation package assertion corrected |
| AC-05 | All available metadata pages retrieved |
| AC-06 | 200-row limit eliminated |
| AC-07 | Images on subsequent pages eligible |
| AC-08 | Mixed image and video albums handled |
| AC-09 | Duplicate IDs removed |
| AC-10 | Per-album and global counts accurate |
| AC-11 | Installed Immich version or blocker documented |
| AC-12 | Documented compatibility contracts implemented and tested |
| AC-13 | Failed refresh retains last good collection |
| AC-14 | Partial refresh cannot replace complete collection |
| AC-15 | Confirmed empty collection handled |
| AC-16 | Concurrent and obsolete results handled safely |
| AC-17 | Discovery runs off the playback thread |
| AC-18 | Credential-safe diagnostics implemented |
| AC-19 | ADB retrieval documented |
| AC-20 | Version 1.9 and code 10 set |
| AC-21 | Automated tests cover changes |
| AC-22 | Applicable regression tests pass |
| AC-23 | Android application compiles |
| AC-24 | Debug APK generated |
| AC-25 | 10,000 synthetic assets tested |
| AC-26 | Existing photo picker preserved |
| AC-27 | Existing user functionality preserved |
| AC-28 | Requirements and implementation documentation completed |
| AC-29 | Deployment and Git authorization respected |
| AC-30 | Proposed Build 003 scope provided |

## Deferred builds

Build 003 will introduce durable shuffle without replacement, fixed ordering, successful primary and companion display accounting, retry/defer for unavailable images, reconciliation of additions/deletions, and a boundary repeat guard. Build 004 covers graphical diagnostics, Build 005 offline caching, Build 006 approved device deployment, and Build 007 production playback validation. Each requires its own authorization to begin.

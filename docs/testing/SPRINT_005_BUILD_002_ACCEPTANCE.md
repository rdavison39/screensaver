# BUILD_002 acceptance checklist (pending)

## Host build
- [ ] Verify full baseline and clean production tree; separate worktree.
- [ ] assembleDebug + testDebugUnitTest pass; record APK version, bytes, SHA-256 and test counts. New history and metadata/settings suites included. Preserve baseline APK.
- [ ] Review diff; no secrets, unrelated files, or generated outputs in source.

## Device acceptance (after owner approval)
- [ ] Normal idle auto-launch, normal photo frame/blur/companion layout, all transitions and motion, random and fixed modes.
- [ ] OK pauses stable photo, motion/background freeze; delayed downloads cannot replace it. Resume and automatic 5-minute resume; press OK during transition, confirm stable image after transition. No permanent UI during playback.
- [ ] Left five previous arrangements, boundary, Right exact sequence, Right at latest new photo; paused state preserved; resume from older display progresses history then new content. Verify no extra shuffle consumption during history replay; dual arrangements correct; source changes reset history; offline replay works.
- [ ] Up panel dates/location/people and missing metadata; scroll details; two-photo border/left-right switch; Back closes menu, second Back exits dream. Verify Home, volume, mute, sleep and power normal. Disable interaction in settings then verify classic exit behavior.
- [ ] Install Pi service only after approval; configure locally, use separate scoped Immich API key and Gmail app password. Test connection and actual email with owner consent; verify certificate mismatch/incorrect token rejected; no publicly exposed service. Verify recipient list, original file and metadata, individual/both, multiple/all, cancel confirmation, refused/oversize/duplicate/offline cases, real receipt by intended recipient only. No real family-wide email without owner approval.
- [ ] Long playback/memory behavior, cache/shuffle persistence, refresh, failed refresh and recovery, offline mode. Source and existing services unaffected.
- [ ] Record actual deployment, pass/fail evidence and release identity; get owner approval before production merge/commit/tag/push.

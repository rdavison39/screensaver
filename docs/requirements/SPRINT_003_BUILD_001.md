# Sprint 3 Build 001 requirements

Review baseline as of 2026-11-26. Application 1.8, version code 9, Git baseline `6ae373e`.

## Objective and scope

Explain why the Sony Bravia slideshow may revisit some photos while missing others. Establish the current implementation, test it where possible, document evidence gaps, and prepare a proposal for Build 002 review.

- Review the repository, Git history, development instructions, architecture, source discovery, selection, caching, duplicates, lifecycle and diagnostics.
- Run the existing build and tests where feasible. Exercise the production picker with 10, 100, 1,000 and 10,000 synthetic IDs. Record coverage, repetitions and relevant limitations.
- Record confirmed behavior separately from suspected device causes. Preserve evidence and source references in version-controlled documentation.

## Development rules

Require explicit approval before functional changes, feature removal, disabling or deprecation, UI changes, physical TV deployment, commits or pushes. Preserve Sony Bravia and Android TV emulator compatibility. Add automated coverage for approved functional changes and run regressions before and after those changes. Protect credentials, tokens and sensitive URLs, preserve unrelated user edits, and maintain version-controlled requirements and investigation records.

Build 001 authorizes inspection, local build and test attempts, non-destructive simulations and documentation. Application logic, configuration, dependencies, caching and server/NAS remain outside this build's implementation scope. Build 002 requires review and approval.

## Deliverables and acceptance

- [Current architecture](../architecture/CURRENT_ARCHITECTURE.md) covers AC-01.
- [Photo repetition investigation](../investigations/SPRINT_003_PHOTO_REPETITION.md) covers AC-02 through AC-12 and AC-16.
- This requirements record and the two companion documents satisfy the documentation deliverable in AC-13. Verify the final worktree and activity for AC-14 and AC-15.

## Proposed Build 002 requirements for review

1. Enumerate all eligible images from selected albums using a verified contract for the deployed Immich version. Deduplicate by server-scoped asset ID. Keep the last successful index when discovery fails and distinguish genuine empty albums from request or schema failures.
2. Instrument discovery and confirmed display events with privacy-preserving identifiers and bounded counters. Validate coverage against server-side album counts on controlled fixtures. Agree on TV diagnostic access before device validation.
3. For shuffle mode, plan one visit per eligible ID per cycle across restarts. Insert new IDs into the remaining rotation, remove ineligible IDs, reshuffle on completion and avoid immediate cycle-boundary repeats where possible. Preserve the setting's fixed-order intent and agree on companion behavior before implementation.
4. Specify when a successful display consumes an ID and how retries, offline fallback, album changes and account/server changes affect the cycle. Bound memory, disk and network cost. Include automated coverage for discovery, selection, restoration, reconciliation and failure handling.

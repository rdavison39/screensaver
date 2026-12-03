# SPRINT_005 BUILD_003 — 2.5.1 / 26

Owner approved combining email commissioning, history of 20 prior arrangements, and missing dual-photo divider correction. BUILD_002 (2.5.0/25) compiled with 56 host tests passing and owner reports all 13 TV checklist items work. Production main remains at 9bd3632; apply cumulative BUILD_002+003 changes in an isolated worktree.

- History retains current + 20 displays, RGB565 previews up to 1600×900 (~57.7 MiB max pixel data plus small backgrounds, references and transient overhead). No additional Pi retrieval for history. Running low/critical or moderate/severe trim callbacks reduce history to six including current; under pressure oldest past entries are discarded first, then furthest future entries if necessary. Preview count can rebuild as new displays appear. Existing allocation-failure fallback remains.
- Divider now drawn opaque warm beige at the proportional seam in the display view, full view height, separate from the image bitmap. Approximately 2–3 physical pixels on 4K at normal scale; follows actual seam/transform rather than fixing a mismatched line in place during pan/zoom. Single and fallback displays have no divider. Replay uses recorded split. Actual visibility on Bravia pending.
- Email implementation from BUILD_002 retained. Deploy its separate TLS service on Pi and configure the Gmail app password and an Immich key with asset.read and original download permission locally. Only authorized peers and configured recipient IDs; original attachments max 16 MiB combined. No automatic sends during build/deploy. Test explicitly to Ron before further recipients. No changes to other Pi services.
- Owner approved startup RAM threshold >95% blocks this build, <=95% allowed, warning >=90%; no active build termination. Other memory safeguards unchanged.

Android host compilation and device acceptance pending. No Git commit/tag/push or deployment by authoring environment.

Authoring verification: seven standalone Kotlin smoke checks passed, 12 simulated Python service tests passed, Bash installer syntax passed. Windows PowerShell/Android SDK unavailable here. Live installation, rendering, memory, authentication and inbox receipt pending.

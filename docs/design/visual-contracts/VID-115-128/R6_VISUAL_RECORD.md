# VID-115–128 visual implementation record · reference revision 1

Development Rules V5.6. The owner-approved HTML, approved media-flow image and prior Settings reference retain their original hashes. The two topology-bearing images are in the private R5 recovery supplement on Seagate. Their original hashes are listed here for later review.

- System overview private original SHA-256 `6205f825c76f447add2fe61fc7a67580bab6840cb0ae5aba69dec1026db03092`
- Network troubleshooting private original SHA-256 `f604970a4af7e9cf8a9afcda97616ee2fe0d0b5b58b5745f006707bafd9b8b45`

The reference was rendered at 1600 × 900. The Android implementation uses the existing dark Settings shell, a native diagram following the TV/VPN/host/storage and independent music paths, text-and-color state labels, a top refresh action and D-pad expandable evidence. The guide uses native blue/teal content cards and generic flows. The illustrative private topology, test selector and demo data are excluded from runtime resources. The native guide uses a vertical sequence adapted for TV scrolling. Wiki-style prose and the media diagram preserve the corrected flow described in the contract.

## Local 1080p comparison

The review ZIP contains the reference renderings at 1600 × 900 and native TV emulator captures at 1920 × 1080 under `verification/visual`. The state labeled “Host reporting unavailable” in the prototype uses synthetic green values for the other services. The blank local profile can independently verify only the running TV app and correctly labels the other links Unknown or Not configured.

| Check | Observation |
|---|---|
| Dashboard structure | Both use a dark navigation rail, top refresh action, status summary, labeled connections and component cards. The native rail retains the existing Settings categories and native focus treatment. |
| Host and storage | The first native checkpoint exposed a storage node below the initial viewport and a host label crossed by an edge. The final APK capture shows the full diagram, unobstructed host label and independent Spotify line. Unmeasured storage is marked Unknown. |
| Remote focus | The first native checkpoint moved focus to Start ScreenSaver during refresh. In the final emulator capture, the focus ring stays on Refresh after the fresh result appears. The TV component also expands via D-pad. The separate guide capture shows a scrolled, focused chapter reached with D-pad while airplane mode was enabled. |
| Guide | The illustrated original supplied structure, connection and photo/video semantics, accent palette and rounded cards. The native version uses a vertical reading order, short labels, and a visible return control. It renders with the app's local resources. |
| Outstanding | The local run shows an Unknown/unconfigured profile and one measured healthy component, the app itself. Equivalent live healthy, degraded, offline, loading and stale service states and 4K readability remain for Bravia acceptance. |

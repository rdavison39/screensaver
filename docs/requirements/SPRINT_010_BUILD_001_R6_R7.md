# R6-R7 approved video recovery requirements

Owner approved the consolidated R6-R7 correction on 2026-12-16. Baseline is the corrected R6-R6 (47) source archive, SHA-256 `2D5B13110E3E5828A6AD97B18CF0551B1DCDD72D24B0F429C37FDFF562E4233A`. Target Android version is 2.10.0-dev1-r6-r7 (48). The Pi service target is 2.10.0-dev1-r6-r7.

| Area | Requirement | Implementation |
| --- | --- | --- |
| DEF-020 rotation | Exhaust currently playable videos before repeating, while repeatedly failing unseen assets cannot hold the cycle indefinitely. | Persist a 30-minute deferral after three asset failures. Rollover can use already presented eligible videos only after all unseen candidates are deferred and a preparation service success was observed recently. Failed reservations never commit history. |
| Recovery | Keep temporary assets for retry and photos as fallback. Do not roll on a service outage. | Deferred assets rejoin selection after expiry; the cycle commits only after measured video presentation. Existing photo path remains. |
| Compatibility | Recheck incompatible media when capabilities or retry time changes. | Six-hour quarantine persists; it is cleared only after an authenticated status response confirms the R7 prep service version. |
| Footage | Preserve source coverage separately from asset rotation. | Merge measured source-time intervals, retain up to 12,000 video records, migrate existing V3 JSON data on read and use actual player position progress through cinematic speed changes. |
| Preparation | Support convertible legacy formats without broad untrusted format sniffing. | Bounded header signatures admit ASF, MPEG-PS, MPEG elementary video, FLV and Ogg to FFmpeg; existing MP4, MOV, AVI, Matroska and MPEG-TS paths remain. |
| Diagnostics | Identify selection, preparation and handoff stage without revealing media IDs or credentials. | Android emits library-specific truncated digests and Pi job prefixes; Pi emits bounded stage and reason. System Health adds discovery, deferral, footage and failure counts. |
| Handoff | Do not silently retain a source verified shorter than the configured minimum. | An explicit below-minimum outcome uses measured original source duration; a short prepared output alone does not establish that the source is too short. |

The Sony and Pi production environment remain on the prior installed versions until separately approved deployment. Physical acceptance and the production three-asset correlation remain outstanding.

## Independent review corrections REV-004 and REV-005

REV-004 removes the dependency on a successful preparation of the unseen tail. Three asset-specific timeouts can create a temporary deferral even when there is no prior preparation proof. The dream then performs a bounded, background preparation probe of an already presented eligible video. The probe never presents the video, spends a reservation or advances the cycle. A successful probe supplies ten minutes of capability evidence; a service outage leaves the cycle untouched and retries the probe at a bounded interval. The same `VideoRecoveryPolicy` decision is used for selection and reservation revalidation. An uninitialized timestamp does not count as proof.

REV-005 accepts merged footage intervals through the supported 24-hour source-time bound on reload, while rejecting negative, overflowing and out-of-range entries. Existing V3 footage JSON is read and merged without reset.

The 1,933 ms preparation output observed on R6-R6 does not establish original source duration or the exact handoff gate. The production cause remains unconfirmed until correlated physical logs are collected.

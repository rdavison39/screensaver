# R6-R6 approved requirements

Owner approved DEF-020, DEF-021 and DEF-022 on December 15, 2026. Target Android version 2.10.0-dev1-r6-r6 (47). R5 source is the verified baseline.

| Item | Required behavior |
| --- | --- |
| DEF-020 | Automatic video rotation recovers after interruption, avoids repeated unsupported assets, retains unseen playable items and photo fallback, and reports clear reasons. |
| DEF-021 | A configurable startup maximum defaults to 35 on Sony's 0?100 music-volume scale. Launch never raises volume and preserves mute. |
| DEF-022 | Startup applies the limit once, gives remote adjustment priority, and restores only after owned Spotify playback ends when the volume remains untouched. Legacy default preferences migrate safely. |

All R5 rotation, history, Spotify, cinematic, health and photo behavior remains in scope for regression.

## ChatGPT review correction

REV-001 permits quarantine up to the 12,000-asset supported rotation inventory. REV-002 persists the replacement startup policy. REV-003 keeps volume ownership through dream termination and avoids blocking the Android main thread for ARC settlement.

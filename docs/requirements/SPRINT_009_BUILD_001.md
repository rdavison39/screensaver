# Sprint 9 BUILD_001 — Audio volume management
Approved December 8, 2026. Cumulative Sprint 8 R3 baseline (version 34) plus Sprint 9 (2.9.0-dev1, 35).

Netflix test: system volume 50 before and after Spotify starts; owner reports louder music and reduces to 40. Regular TV test 40 throughout. HDMI ARC unchanged. This supports source loudness differences, not a confirmed startup volume increase.

Startup modes: match, relative (default 75%), fixed (default 15%), remembered (fallback current). All subject to startup cap (default 25%). Fade over 5 seconds (default on), respect mute (default on), remote changes take priority, restore TV volume when owned playback stops and restoration is safe. Do not start music if volume preparation fails; photos continue. No Pi changes. Settings persist separately from Spotify credentials. No deployment or Git write without separate approval.

Acceptance: automatic Netflix and cable starts; manual launch; muted launch; fade; remote during and after fade; safe exit restore; settings persistence; unavailable Spotify; account changes; photo regression. Verify actual HDMI ARC response and Spotify asynchronous changes. Pure policy checks run locally; Android Gradle and physical tests pending. No claim of full acceptance.

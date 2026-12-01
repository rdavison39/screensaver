# BUILD_003B — bounded photograph prefetch
Version 2.0.2 (13).
Read-only shuffle lookahead; fixed-order lookahead; up to three decoded individual photos, one background request, 30-second failure backoff. Consume only on normal playback; existing draw-based progress unchanged. Clear on source/inventory change and shutdown. Keep current image on misses. Companion images may use the same buffer. No disk-cache or offline playback feature. No server changes.
Acceptance: compile and existing tests; verify buffer hits and album isolation, shuffle restart, slow network and source changes on emulator. Three individual photos, not three composed frames; cycle rollover may miss. Physical TV memory and timing unverified.

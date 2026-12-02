# SPRINT_004 BUILD_001A — 2.4.1 (22)
Owner approved: preserve walnut rim; independent opaque full-size blurred background with crossfade; randomized expand/shrink/pan (40/40/20), 4–10% zoom, varied focal points and pan directions; no cropping during dwell motion; preserve nine transitions and companion photos, caching, shuffle and Immich. Existing transition transforms remain unchanged in character and may temporarily clip photos. Configuration deferred.

Build: 1536 MB Gradle heap, two workers, no parallel, in-process Kotlin. Separate patch application and compilation. Target FrameBlurTest and PhotoMotionTest; physical acceptance requires approval before installation. No commit or push without approval.

Evidence: BUILD_001 42 tests passed and rim visually approved. BUILD_001A source patch prepared; Android compilation, tests and TV acceptance pending. Verify background coverage during every transition and dwell, companion updates, motion variety, and performance. Continuous randomized coordinates avoid identical patterns probabilistically; consecutive motion categories may repeat.

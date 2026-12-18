# R6-R2 implementation and test traceability

| Item | Implementation and evidence |
|---|---|
| DEF-013 | The previous overlay piped exceptions from advisory playback reads into the same global Spotify-unavailable message as control failures. Post-command reads now record independent playback observations. The overlay keeps genuine control errors, shows scoped advisory failures, and preserves successful command evidence. Tests exercise timeout, 401/403, 429, missing player, stale and obsolete requests. The owner's exact production exception is unknown. |
| DEF-014 | NAS details show mount identity and type, separately monitored read access, reason, time, impact, and action. A verified mount does not prove Immich access or sample readability. |
| DEF-015 | Collects bounded systemd Docker/proxy results, kernel/OS/model, resources, effective mount and optional media read. Maps independent Immich reachability and scoped upstream observations. Individual Immich container statuses are explicitly Not monitored where the existing sandbox has no safe probe. |
| DEF-016 | Native two-pane health map, inline component details, and grouped technical rows. Visual comparison and D-pad evidence are in the candidate's visual record. |
| DEF-017 | Uses Linux `O_PATH` and fdinfo mount ID to identify the effective mount. Tests cover automount order, wrong and hidden mounts, missing/unreadable evidence, escapes, and file access. A read-only Pi check resolved the expected effective CIFS mount as Healthy. |
| VID-129 | The seven-node workflow diagram is the primary System overview & health surface. |
| VID-130 | TV, configured VPN, Pi host, Immich, Video Prep, Spotify and NAS are shown. Spotify uses its independent TV link. The current preparation transport determines the map path. |
| VID-131 | State text and symbols appear on nodes and connection marks. Measured links are drawn separately and their checks are available in component details. |
| VID-132 | Selectable native Android TV node buttons with explicit directional routes. |
| VID-133 | OK opens the component in the inline right pane, without extra windows. |
| VID-134 | Docker and proxy under the host, with Immich technical services and both access paths under Immich. |
| VID-135 | Each component shows evidence, impact, and a scoped next action. Dependency failures do not invent a downstream outage. |
| VID-136 | Refresh time, last check, last success and observed time are distinct. Old measured results age to Stale. |
| VID-137 | Real readiness, independent paths, resources and mount evidence use existing scoped requests and fixed local collector inputs. Android unit tests and host regressions verify partial evidence. |
| VID-138 | All seven boxes are individually focusable. The focus ring and selected state have separate treatments. |
| VID-139 | The right-hand detail pane scrolls independently. Local configured fields and observations carry explicit labels. |
| VID-140 | The main map stays uncluttered. Initial detail pane prompts to select a component. |
| VID-141 | Refresh keeps the selected component and its detail scroll. Back from the detail pane restores its map button. |
| VID-142 | The released view uses measured or labeled configured data. The reference simulator remains in design evidence. |

See `SPRINT_010_BUILD_001_R6_R2_ACCEPTANCE.md` and the candidate receipt for actual outcomes and deferred device checks.

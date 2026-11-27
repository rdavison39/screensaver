# Changelog

## 0.3.0 (Build 003)

- Added a separate monitoring-only production installer and scoped rollback artifact.
- Added service-level monitoring-only enforcement, cycle durations and Docker exec verification counters.
- Recorded the Phase A–D production checkpoint. Automatic recovery activation and disruptive tests require separate approval.

## 0.2.0 (Build 002)

- Restored the original Build 001 requirements and added assertions for the five audit gaps.
- Added a durable Docker exec ledger, guarded systemd mount and Immich recovery, maintenance controls and dry run.
- Prepared deployment and rollback tooling and documented the future live validation plan.

## 0.1.0 (Build 001)

- Added monitoring-only SMB, Linux mount, host reference and Docker namespace probes.
- Added bounded workers, structured diagnostics, durable outage history, atomic JSON status and CLI.
- Added Windows regression tests and deployment design notes.

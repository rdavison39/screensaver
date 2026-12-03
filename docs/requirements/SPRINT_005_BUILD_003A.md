# BUILD_003A — Photo mail transport diagnostics

- BUILD_003 TV showed "Email not confirmed" on repeated photo sends. Pi trace showed successful responses but no photo POST, and only the successful test email in the request database. Root cause not yet confirmed.
- Use a new pinned TLS client per operation, explicitly close connections, retain no automatic retry, and allow a longer bounded response timeout for photo preparation and SMTP.
- Build JSON arrays explicitly for Android compatibility; emit safe request stages and exception class names only. Never log keys, token, recipient details, asset IDs or exception messages.
- Preserve existing settings, playback, history and divider. No Pi reinstall; retain existing diagnostic service until resolved.
- Verify 63 host tests and one actual photo email to the configured test recipient. If delivery is uncertain check Pi records and inbox before retrying.

## Results (December 3, 2026)
63 host tests passed; installed 2.5.2/27 verified. Recipient GET and photo POST completed over TLS, photo POST HTTP 200 in about 14.2 seconds. Pi database recorded successful Gmail acceptance; owner confirmed receipt. Exact original cause of prior failure remains unproven because multiple transport changes were made together. Owner reports all final functional checks work. Trace-enabled Pi source retained in closeout. No new Android build needed for documentation and collector corrections.

# BUILD_003 acceptance

- [ ] Host build and full regression: at least 61 tests, zero failures/errors/skips.
- [ ] Save 2.5.0 APK, verify 2.5.1/26 installed, no uninstall/data clear.
- [ ] Verify all 13 previously accepted TV behaviors. Left 20 prior displays after 21+ actual displays, boundary, right exact sequence, skip at latest. Verify dual layouts replay; pressure may shorten history.
- [ ] Observe thin visible divider in pair during motion, pause, replay and transitions; single photo has no divider. Verify original frame, blur and motion unchanged.
- [ ] Compare adb dumpsys meminfo after start and after 21+ displays and several hours; investigate growth/restarts.
- [ ] Pi install isolated service; verify active and LAN-only TLS, no other service changes. Configure Gmail app password and scoped Immich key privately.
- [ ] Configure TV email endpoint, certificate fingerprint, access token locally. View six names. Test email to Ron, verify inbox. Then send one actual photo to Ron; verify original attachment and metadata. Test selected pair/both, multiple and all recipient UI without sending to other recipients unless explicitly approved. Cancel confirmation; verify no duplicate and clear errors.
- [ ] Record acceptance and authorize Git closeout separately.

Rollback: reinstall preserved signed debug 2.5.0 using adb install -r -d, not uninstall. Disable Pi mail independently using sudo systemctl disable --now screensaver-mail.service. Keep private configuration and request DB for future recovery.

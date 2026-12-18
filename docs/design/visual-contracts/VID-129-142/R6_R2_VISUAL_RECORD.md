# Interactive System Health visual record

The revision 1 HTML and contract were checksum-verified and registered byte for byte. The protected earlier R6 guide images were verified against the original hashes. The interactive reference was rendered in Edge at 1920 × 1080. The browser interaction checks covered initial details, arrow navigation, selection, fault details and action, refresh retaining selection, and Escape restoring map focus.

The native page retains the TV Settings navigation rail. Its dark layout places the seven focusable map nodes on the left and scrollable component details on the right. The native diagram depicts the TV-to-Spotify link independently and places technical services inside grouped details. The approved browser scenario examples are illustrative. The native view uses only real checks and configured information. Reference and native captures are under `verification/visual` in the handback.

The first 1080p checkpoint exposed clipped TV, Spotify and preparation labels and a partially hidden legend. The final build preserves the map-specific styles through the Settings style pass and reduces the panel height. The final captures show every node label and the complete legend.

| Comparison | Observed final candidate behavior |
|---|---|
| Arrangement and hierarchy | The native map and detail panel match the reference's left/right structure. The Settings rail remains in view. The verified TV-to-Spotify path occupies the top row, independent of the Pi. |
| Unknown and supporting details | The initial map showed unknown nodes and a selection prompt. D-pad selected Immich, NAS and Spotify. Spotify detail focus was visible and Back restored the Spotify map focus while preserving its selection. |
| Healthy, degraded and offline | A loopback-only synthetic Immich API returned version success, HTTP 503 and a timeout. The corresponding TV-to-Immich edge and component changed together. Unmeasured upstream and storage kept their independent states. |
| Refresh and cancellation | Loading, cancellation and the retained Immich detail selection were observed. Last refresh time remained visible. |
| Remaining acceptance | Confirm 4K readability, real Spotify, VPN, NAS and service detail states, and aged or Not monitored cases on the separately authorized physical acceptance run. The native pane uses Android TV sized rows, while the reference uses compact web separators. |

# Tavakkol APK status

## Stage 1 CLOSED — v1.4.35 published (2026-12-19)

- Source commit: `a4e83cdf0fe6f376a8d3f1e4b6f6d73808ba21d2` (`main`, artifact CI run `50520962618`,
  tag CI run `50525264278`). Tag: `v1.4.35`.
- Released APK: `Tavakkol-release.apk` — 37,111,385 bytes, SHA-256
  `411b73f4c91c4bc0fe68fea4beb04bdd512a73007717f8099bab8e05f68c4680`.
- Identity: package `com.focusblocker.app`, versionName `1.4.35`, versionCode `43`.
- Release: https://github.com/elyasyy23-lgtm/FocusBlocker/releases/tag/v1.4.35
- Stage 1 gate: PASSED — owner installed the v1.4.35 test APK on the device and confirmed the
  unknown-browser results-page guard works; Stage 2 (tag, release, hub) executed after confirmation.

---

# Historical: Tavakkol Stage 1 APK status (v1.4.26, kept as-is)

- Guard commit: `e46b360` on `main` (pushed, CI green run `46053850808`).
- Staged APK: `/storage/emulated/0/Download/Tavakkol-release.apk`
- Known size: `37113182` bytes (matches artifact zip entry `Tavakkol-release.apk`).
- Known SHA256: `fbdfb9dedb06faa20011ccaf97afeeea823493c8d5199158b4de1cdc41de1544`
- Expected identity: package `com.focusblocker.app`, versionName `1.4.26`, versionCode `35`.
- Badging: NOT re-verified in this turn because `aapt`/`aapt2`/`apkanalyzer` was not found and further read-only verification commands were blocked by the session exploration guard.
- Duplicate cleanup: `/storage/emulated/0/Download/Tavakkol-v1.4.26-35-stage1.apk` was identified as stale/duplicate; removal was attempted earlier but interrupted by tool abort. Please confirm only `Tavakkol-release.apk` remains before install testing.
- Stage 1 gate: no `v*` tag, no release, no hub/docs publish until owner confirms install/test.

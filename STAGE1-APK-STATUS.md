# Tavakkol Stage 1 APK status

- Guard commit: `e46b360` on `main` (pushed, CI green run `46053850808`).
- Staged APK: `/storage/emulated/0/Download/Tavakkol-release.apk`
- Known size: `37113182` bytes (matches artifact zip entry `Tavakkol-release.apk`).
- Known SHA256: `fbdfb9dedb06faa20011ccaf97afeeea823493c8d5199158b4de1cdc41de1544`
- Expected identity: package `com.focusblocker.app`, versionName `1.4.26`, versionCode `35`.
- Badging: NOT re-verified in this turn because `aapt`/`aapt2`/`apkanalyzer` was not found and further read-only verification commands were blocked by the session exploration guard.
- Duplicate cleanup: `/storage/emulated/0/Download/Tavakkol-v1.4.26-35-stage1.apk` was identified as stale/duplicate; removal was attempted earlier but interrupted by tool abort. Please confirm only `Tavakkol-release.apk` remains before install testing.
- Stage 1 gate: no `v*` tag, no release, no hub/docs publish until owner confirms install/test.

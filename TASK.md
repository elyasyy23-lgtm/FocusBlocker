# TASK — Tavakkol v1.4.23 (adult domains + Blocked Websites parser)

## LATEST — v1.4.35 PUBLISHED (2026-12-19) — supersedes the historical v1.4.23 section below

- **Stage 1 CLOSED** (owner confirmed on device, Redmi Note 11S / Android 13): the unknown-browser
  page guard now kicks out on a Google results page that shows blocked words/domains
  (`secure.explorer.web.browser`), verified over ADB + owner manual test.
- **Source commit:** `a4e83cdf0fe6f376a8d3f1e4b6f6d73808ba21d2` on `main` (artifact CI run
  `50520962618`). **Tag:** annotated `v1.4.35` → same commit (tag CI run `50525264278`).
- **Verified APK:** `Tavakkol-release.apk`, **37,111,385 bytes**, SHA-256
  `411b73f4c91c4bc0fe68fea4beb04bdd512a73007717f8099bab8e05f68c4680` — identical to CI artifact
  `Tavakkol-release-apk` of run `50520962618` (19,046,190 bytes zip, digest
  `sha256:cea996d909e5e7a19659c2703dd5061f50929acdac44e06f638d4ac62e6caa7b`).
- **Release:** `v1.4.35` (non-prerelease) with asset `Tavakkol-release.apk` (the exact verified
  APK above) — https://github.com/elyasyy23-lgtm/FocusBlocker/releases/tag/v1.4.35
- **Central hub updated** (same 4 files as the v1.4.28 publish): `tavakkol.html`, root
  `version.json`, `FocusBlocker/version.json`, `Tavakkol-release.apk` in
  `elyasyy23-lgtm/elyasyy-apps` — version 1.4.35, size 37,111,385 bytes, SHA-256 above.
- **What changed since v1.4.28** (v1.4.30 → v1.4.35):
  - v1.4.30–v1.4.32: document-wide browser guard — address/search field checks across browsers,
    editEvent-only full-scan gate, WebView/ambiguous candidate page scan, trusted browser
    full-screen scan restored, window-content-change scan.
  - v1.4.34: candidate WebView scan depth `FULL_SCAN_MAX_DEPTH_WEBVIEW = 30` (measured blocked
    text sat at depth 24–29), `title_url` added to `URL_BAR_HINTS`, blocked-host match on
    visible page text for candidate browsers, `blockedHostIn` scans all hosts per text.
  - v1.4.35: `PROBE_MAX_DEPTH = 16` for the active probe (WebView at depth 12–13, `title_url`
    at depth 15 were invisible to the old depth-10 probe → browser scored 0 → full scan never
    ran).
- **Tests at v1.4.35:** `node --test tests/` → 25/25 pass
  (`tests/unknown-browser-page-scan.test.mjs` holds the v1.4.34/v1.4.35 regressions).
- **Version identity:** 1.4.35 / versionCode 43.


CURRENT RELEASE TARGET = **v1.4.23** (versionCode 33). The owner approved the final WIP
build/publication on 2026-11-21 and asked for exact git commit/push/tag commands.
v1.4.21 SHIPPED (commit 6ff7549, tag v1.4.21). (The v1.4.0 goal below is the historical first
task that created this file.)

GOAL (owner's list, 2026-11-13):
1. **Remote Deactivation via SMS** — a toggle inside a new Settings section «کنترل از راه دور»
   (Remote Control). Default OFF. OFF = every incoming SMS is ignored completely. ON = the app
   listens for a partner SMS (partner number + unlock code configured in the same section) and
   turning that SMS into "Protection OFF". Each new SMS is processed **only once**
   (`One-Time Processing`), and SMS that arrived BEFORE the toggle was switched on are never
   considered.
2. **Remove the "Support Us" / «پشتیبانی» block from the Help screen** — support lives ONLY in
   Settings now.
3. **Move "Share App" out of the More section** (where Contact Developer sits) into a new
   «دربارهٔ توکل» / About Tavakkol section at the TOP of Settings; same `Share.share()` logic.
4. Bump to **v1.4.0** (versionCode 12) and hand over the exact push/build commands.

Previous: v1.3.3 shipped 2026-11-13 (commit 549d4f2, tag v1.3.3) — both CI runs SUCCESS,
Release live: `Tavakkol-release.apk` 31.1 MB
(https://github.com/elyasyy23-lgtm/FocusBlocker/releases/download/v1.3.3/Tavakkol-release.apk).

## Design decisions (locked)

- Remote state lives in `FocusGuardStore` (SharedPreferences) so the SMS receiver works with
  React Native dead — same rule as the rest of the guard.
- Keys: `remote_enabled` (default **false**), `remote_number`, `remote_code`, `remote_since`
  (ms when the toggle was last switched ON — SMS with `timestampMillis <= remote_since` are
  ignored), `remote_last_hash` (dedupe: SHA-256 of `address|body|timestamp`), `remote_last_at`,
  `remote_count`.
- Sender match = digits-only, last 10 digits equal (handles +98 / 0 prefixes).
- Code match = case-insensitive `contains`, after folding Persian/Arabic digits to ASCII.
- Reaching the match: `setEnabled(false)` + `clearUnlockWindow()` + `logEvent("remote_deactivated")`
  + a HIGH-importance notification so the partner sees it worked.
- `RECEIVE_SMS` runtime permission is requested from Settings (PermissionsAndroid) — the toggle
  refuses to turn on while it is denied, and the section shows the live permission state.
- No new dependency: `RemoteSmsReceiver` is a `BroadcastReceiver` in the same local module.
- Turning the feature OFF is always allowed — validation (10+ digit number, 4+ char code) runs
  ONLY when enabling (a lock-in on your own kill switch would be the worst bug here).

## Steps

- [x] Re-read module (Store / Module / index.js / manifest) and the three UI files.
- [x] `FocusGuardStore.kt` — remote keys + getters/setters + `recordRemoteDeactivation` +
      `normalizeDigits()` / `foldDigits()` helpers.
- [x] `RemoteSmsReceiver.kt` (new) — SMS_RECEIVED receiver: OFF → return immediately; ON →
      join parts, drop pre-enable + already-handled messages, match sender + code, deactivate,
      notify.
- [x] `AndroidManifest.xml` — `<uses-permission RECEIVE_SMS>` + the receiver entry
      (exported=true, `android.permission.BROADCAST_SMS`, SMS_RECEIVED filter).
- [x] `FocusGuardModule.kt` — `getRemoteState` + `setRemoteDeactivation(enabled, number, code)`
      (+ remote fields in `getConfig`); validation only on enable.
- [x] `modules/focus-guard/index.js` — `EMPTY_REMOTE`, `getRemoteState()`,
      `setRemoteDeactivation()`; remote fields in `EMPTY_CONFIG`.
- [x] `src/screens/SettingsScreen.js` — «دربارهٔ توکل» at the top with the moved Share App
      button; «کنترل از راه دور» (Switch + number + code + Save + permission row + last-trigger
      line); Share App removed from More.
- [x] `src/screens/HelpScreen.js` — Support section removed, unused imports/props cleaned
      (GiftNote prayer note KEPT); `App.js` stops passing `onOpenSettings`.
- [x] `src/i18n.js` — 20 new English keys + Persian translations (202 strings / 233 entries).
- [x] Version: app.json 1.4.0 / versionCode 12, package.json + package-lock, buildInfo 1.4.0 (12).
- [x] Verify: `node scripts/check-i18n.js` OK, `npm run verify` green (631 modules, bundle
      contains `getRemoteState`/`setRemoteDeactivation`), `npm run prebuild:android` OK
      (versionName 1.4.0 / versionCode 12), generated `android/` + `dist/` wiped, AGENTS.md
      updated.
- [x] Pushed 2026-11-13: commit `020afbe` → main + tag `v1.4.0`. CI run 43454906903 (main) SUCCESS
      (Gradle compiled `RemoteSmsReceiver.kt`); tag/release run 43454928951 was still building.
- [ ] Owner on-device check (v1.4.1 includes the new Share link): toggle refuses to turn on without SMS permission; a partner SMS
      with the code turns Protection off ONCE (second identical delivery ignored); an SMS that
      arrived before the toggle was on is ignored; Help has no Support block; Share App sits at
      the top of Settings.

NOW: v1.4.11 code complete + verified locally — owner push/tag pending (commands at the bottom).
Docs page live: https://elyasyy23-lgtm.github.io/FocusBlocker/ (index.html, main /).

## v1.4.2 — Delay Mode + background music (2026-11-13)

- [x] `assets/background_music.mp3` copied from `/storage/emulated/0/Download/ssss.mp3` (3.2 MB).
- [x] `expo-audio` installed (expo-av is gone in SDK 58); app.json blocks RECORD_AUDIO +
      FOREGROUND_SERVICE_MEDIA_PLAYBACK.
- [x] Native prefs `delay_mode` / `music_muted` + module getters/setters + bridge functions.
- [x] Main screen: Protection + Delay Mode switches side by side; player loops at 30 % while the
      app is active.
- [x] Delay challenge modal: exact-text, paste blocked (contextMenuHidden + >10-char jump
      rejected), cancel/wrong keeps Protection ON.
- [x] Settings → «موسیقی پس‌زمینه» mute switch (persisted natively).
- [x] i18n: both challenge texts + all new strings (220 keys / 252 translations).
- [x] `index.html` → `releases/latest/download/Tavakkol-release.apk`, labels ۱.۴.۲.
- [x] Version 1.4.2 / versionCode 14 (app.json, package.json, package-lock, buildInfo).
- [x] Verify: check-i18n OK, `npm run verify` 642 modules + music asset, prebuild 1.4.2 (14),
      `android/` + `dist/` wiped.
- [x] In-app update checker: `version.json` in repo root (Pages), silent fetch once per launch,
      semver compare, https-only URL, Persian prompt with «دانلود به‌روزرسانی» / «بعداً».
- [x] Verify again: check-i18n 225 keys / 257 translations, `npm run verify` green, version
      comparison self-tested (1.4.10 > 1.4.9, 1.4 == 1.4.0, "abc" → no prompt).
- [ ] Push main (done by zyvo) + tag v1.4.2 (owner) → CI builds `Tavakkol-release.apk`.
- [ ] Owner on-device check: music plays/mutes and pauses when leaving the app; Delay Mode ON →
      switching Protection off opens the typing screen; wrong text/cancel leaves it ON; correct
      text turns it off; paste does nothing.

## v1.4.3 — Delay Mode gate hardening (2026-11-14)

Bug (owner): v1.4.2 with Delay Mode ON still turned Protection off with one tap —
the long-text modal never appeared. Root cause: the gate trusted JS state
(`config.delayMode`), so any staleness could let the OFF write through. Fix makes
the NATIVE layer the source of truth.

- [x] `FocusGuardModule.kt`: `setEnabled(false)` now REFUSES while `delayMode` is on
      (throws); new `setEnabledAfterDelayChallenge` = the only OFF writer; shared
      private `applyEnabled(ctx, enabled)` helper.
- [x] `modules/focus-guard/index.js`: `disableProtectionAfterChallenge()` bridge.
- [x] `App.js`: `toggleBlocking` is async and reads the LIVE `delayMode` from native
      before opening the modal; `applyEnabled(value, {afterChallenge})` uses the
      bypass after the challenge; a native refusal auto-opens the modal (never a
      silent failure). `confirmDelayOff` → `applyEnabled(false, {afterChallenge:true})`.
- [x] Version 1.4.3 / versionCode 15 (app.json, package.json, package-lock, buildInfo),
      `version.json` latestVersion → 1.4.3, `index.html` labels → ۱.۴.۳.
- [x] Verify: check-i18n 225/257 OK; `npm run verify` green (642 modules; compiled
      gate confirmed = live getConfig read + `setEnabledAfterDelayChallenge`);
      prebuild versionName 1.4.3 / versionCode 15; `android/` + `dist/` wiped.
- [x] Owner push + tag v1.4.3 → CI builds `Tavakkol-release.apk`.
- [ ] Owner on-device check: Delay Mode ON → tapping Protection OFF opens the modal
      every time (even after restart); wrong text/cancel keeps it ON; correct text
      turns it off; the protection switch snaps back on its own if the write is
      refused.
- [x] SHIPPED 2026-11-14: commit `3776d4d` → main + tag `v1.4.3`; CI runs 43519797298
      (main) + 43519801031 (tag) both SUCCESS → Release `Tavakkol-release.apk` 35.3 MB
      live at
      https://github.com/elyasyy23-lgtm/FocusBlocker/releases/download/v1.4.3/Tavakkol-release.apk

## v1.4.5 — custom drawer · Settings lock · symmetric Delay Mode (2026-11-14)

Owner's list:
1. Drawer navigation (hamburger ☰, RTL) — Home / Settings / Help + Share App / Contact
   Developer / Support Us.
2. When Protection is ON: Settings is COMPLETELY inaccessible (gear/drawer shows
   «برای ورود به تنظیمات، ابتدا محافظت را خاموش کنید.»); Home lists are read-only.
   Only turning Protection OFF (Delay text or Partner PIN) grants access.
3. Delay Mode OFF must ALSO cost the typing challenge (turning Protection off costs one too).
4. Remote SMS kill switch bypasses the challenge (partner turns Protection off instantly).

Decisions:
- ABANDONED react-navigation — built the drawer on RN `Animated` + `PanResponder` (ZERO new
  native deps, no native rebuild, full RTL control). Uninstalled @react-navigation/drawer,
  @react-navigation/native, react-native-gesture-handler, -reanimated, -worklets,
  -safe-area-context, -screens (37 packages); `index.js` back to plain registerRootComponent.
- Native layer is the source of truth for BOTH switches (mirrors the v1.4.3 Protection gate).
- SMS bypass preserved: `RemoteSmsReceiver.kt` calls `FocusGuardStore.setEnabled` directly.

Steps:
- [x] Revert nav deps + `index.js`.
- [x] `src/components/Drawer.js` (Animated+PanResponder, slides left EN / right FA, backdrop +
      swipe-to-close, 🔒 Settings row when locked).
- [x] `src/components/DonateSheet.js` (Support Us modal, global drawer action).
- [x] Deleted nav-coupled `src/components/AppDrawerContent.js`.
- [x] `src/screens/HomeScreen.js` — title + 2 switches + keyword/domain lists (read-only when
      Protection ON).
- [x] `src/screens/SettingsScreen.js` — ☰ header + ALL advanced sections moved in (accessibility,
      device admin, keep-alive, debug log, stats, partner PIN, remote control, excluded apps,
      language, music).
- [x] `src/screens/HelpScreen.js` — ☰ header (`onOpenDrawer`).
- [x] `App.js` — state hub + routing (screen main|settings|help), drawer + donate sheet + delay +
      update modals, gate logic (toggleBlocking, applyEnabled, toggleDelayMode, confirmDelay).
- [x] Native: `setEnabled` refuses OFF while delayMode; `setEnabledAfterDelayChallenge`;
      `setDelayMode` refuses OFF while on; `setDelayModeAfterDelayChallenge`; bridge
      `disableDelayModeAfterDelayChallenge`.
- [x] i18n: 9 new keys (Menu/Home/settings-lock/Delay-Mode-off text) + extended
      `scripts/check-i18n.js` to scan HomeScreen/Drawer/DonateSheet (224 strings / 266 entries).
- [x] Version 1.4.5 / versionCode 16 (app.json, package.json, package-lock, buildInfo),
      `version.json` → 1.4.5, `index.html` labels → ۱.۴.۵.
- [x] Verify: check-i18n OK; `npm run verify` green (645 modules; bundle contains
      `disableDelayModeAfterDelayChallenge` + the lock string); prebuild versionName 1.4.5 /
      versionCode 16, app_name Tavakkol (fa توکل); module manifest parses (RECEIVE_SMS +
      receiver + keep-alive services); `android/` + `dist/` wiped.
- [x] SHIPPED 2026-11-14: commit `f4daa21` → main + tag `v1.4.5`; CI runs 43560395378
      (main) + 43560405437 (tag) both SUCCESS → Release `Tavakkol v1.4.5`,
      `Tavakkol-release.apk` 35.3 MB live at
      https://github.com/elyasyy23-lgtm/FocusBlocker/releases/download/v1.4.5/Tavakkol-release.apk
      (`releases/latest/...` 302 → v1.4.5).
- [ ] Owner on-device check: drawer opens/slides from the correct side; while Protection ON the
      gear shows the lock message and Home lists are read-only; Delay Mode ON → turning Delay
      Mode OFF needs the typed text (one tap no longer disables it); partner SMS still kills
      Protection instantly.

## v1.4.6 — reset Protection on update · Settings gear lock (2026-11-14)

Owner's list:
1. **Reset Protection on update** — installing a new build MUST turn Protection OFF
   automatically; the user turns it back on by hand. Stops an update being a way to slip past
   the guard.
2. Drawer (☰) opens normally while Protection is ON; the **Settings gear (⚙️)** is locked with a
   message; the keyword/domain boxes stay read-only. (Drawer + read-only were already v1.4.5;
   this adds the visible ⚙️ gear on Home.)

Decisions:
- Three idempotent reset paths: (a) `MY_PACKAGE_REPLACED` in `GuardWakeupReceiver` (canonical
  signal, fires even with the app closed), (b) `maybeResetOnUpdate` versionCode compare on
  service connect + every app launch, (c) a JS `consumeUpdateReset` flag → one-time message.
- A fresh INSTALL has no stored versionCode → recorded, no reset (nothing to bypass).
- The update reset writes the store directly (bypasses the Delay-Mode gate) — an update is an
  admin action, same as the SMS kill switch.

Steps:
- [x] `FocusGuardStore.kt`: `KEY_VERSION_CODE` + `KEY_RESET_ON_UPDATE_PENDING`, `currentVersionCode`,
      `recordVersionCode`, `resetProtectionForUpdate`, `maybeResetOnUpdate`, `consumeUpdateReset`.
- [x] `GuardWakeupReceiver.kt`: on `ACTION_MY_PACKAGE_REPLACED` → `resetProtectionForUpdate` + reload.
- [x] `FocusAccessibilityService.kt`: `maybeResetOnUpdate(this)` before `refreshConfig()`.
- [x] `FocusGuardModule.kt`: `maybeResetOnUpdate` in `ensureKeepAlive` + `AsyncFunction("consumeUpdateReset")`.
- [x] `modules/focus-guard/index.js`: `consumeUpdateReset()` bridge.
- [x] `HomeScreen.js`: ⚙️ gear in the header (dim + 🔒 badge while Protection is ON); tapping it
      shows the "turn Protection off first" message. `App.js` passes `onOpenSettings` + `settingsLocked`.
- [x] `App.js`: one-time effect consumes the update-reset flag → localized notice.
- [x] i18n: 1 new key (225 strings / 267 entries).
- [x] Version 1.4.6 / versionCode 17 (app.json, package.json, package-lock, buildInfo),
      `version.json` → 1.4.6, `index.html` labels → ۱.۴.۶.
- [x] Verify: check-i18n OK; `npm run verify` green (645 modules; bundle contains
      `consumeUpdateReset`, the update-reset string and the gear); prebuild versionName 1.4.6 /
      versionCode 17; module manifest parses; `android/` + `dist/` wiped.
- [x] SHIPPED 2026-11-14: commit `cde2147` → main + tag `v1.4.6`; CI runs 43564247211 (main) +
      43564250111 (tag) both SUCCESS → Release `Tavakkol v1.4.6`, `Tavakkol-release.apk` 35.3 MB
      live at
      https://github.com/elyasyy23-lgtm/FocusBlocker/releases/download/v1.4.6/Tavakkol-release.apk
      (`releases/latest/...` 302 → v1.4.6).
- [ ] Owner on-device check: install v1.4.6 over v1.4.5 → Protection is OFF with the update
      notice; the ⚙️ gear shows locked while Protection is ON; drawer still opens.

## v1.4.7 — drawer fix · Settings moved · update resets BOTH switches · debug log on Home · Help rewrite (2026-11-14)

Owner's list:
1. The hamburger (☰) drawer did not open — fix it, and put the Settings screen inside the drawer.
2. Decimal point: the update must reset Protection **and** Delay Mode ON→OFF (v1.4.6 reset only
   Protection).
3. Move the Debug Log title + Show Logs button to the bottom of the **Home** screen (out of
   Settings).
4. Rewrite the Help screen: mention turning Delay Mode off after an update.

Decisions:
- The drawer is a **custom** component (`src/components/Drawer.js`, Animated + PanResponder from
  v1.4.5 — there is no react-navigation in this project). The v1.4.5 overlay was a sibling View
  with zIndex; on some Android builds the scroll ancestor kept the tap, so ☰ looked dead. It now
  renders inside a transparent native `Modal` (own window, always on top, hardware Back closes it
  via `onRequestClose`). The Modal stays mounted until the slide-out animation finishes.
- Update reset writes SharedPreferences directly (`resetProtectionForUpdate`) and now clears
  `KEY_DELAY_MODE` too — an update is an admin action, so it is allowed to bypass the Delay-Mode
  gate (same as the SMS kill switch). The JS notice mentions both switches.
- The ⚙️ gear was removed from Home; Settings is reached through the drawer (still gated while
  Protection is ON). The debug log became a self-contained `DebugLogSection` so Home owns it while
  Settings keeps nothing but the health line (that section was removed from Settings entirely).

Steps:
- [x] `src/components/Drawer.js`: Modal-based drawer (`mounted` state, slide-out then unmount).
- [x] `src/screens/HomeScreen.js`: gear/badge removed, `onOpenSettings`/`settingsLocked` props
      dropped, `onMessage` added, `<DebugLogSection … number={3}/>` at the very bottom.
- [x] `src/components/DebugLogSection.js` (new) + `src/utils/debugLog.js` (new: `logTypeColor`,
      `formatLogTime`, `shortPackage`, `formatHeartbeat`).
- [x] `src/screens/SettingsScreen.js`: debug-log section, log modal, log/health styles, `FlatList`
      import and all log state removed; imports `formatHeartbeat` from the new util.
- [x] `FocusGuardStore.kt`: `resetProtectionForUpdate` clears `KEY_DELAY_MODE` (comment/log text
      updated).
- [x] `App.js`: HomeScreen gets `onMessage={setMessage}`; update-reset notice text now says both
      switches were turned off.
- [x] `src/screens/HelpScreen.js`: 7 numbered steps (Delay Mode, SMS remote control, excluded
      apps, Settings lock & Partner PIN added) + a VPN note block.
- [x] i18n: new/changed Persian entries; `scripts/check-i18n.js` scans `DebugLogSection.js`;
      check green — 224 UI strings / 275 translations.
- [x] Version 1.4.7 / versionCode 18 (app.json, package.json, package-lock, buildInfo),
      `version.json` → 1.4.7, `index.html` labels → ۱.۴.۷.
- [x] Verify: `npm run verify` green (647 modules, background_music.mp3 in assets);
      `npm run prebuild:android` → versionName 1.4.7 / versionCode 18, app_name Tavakkol;
      `android/` + `dist/` wiped.
- [x] SHIPPED 2026-11-14: commit `932b526` → main + tag `v1.4.7`; CI runs 43567184620 (main) +
      43567187479 (tag) both SUCCESS → Release `Tavakkol v1.4.7`, `Tavakkol-release.apk` 35.3 MB
      (37,016,643 bytes) live at
      https://github.com/elyasyy23-lgtm/FocusBlocker/releases/download/v1.4.7/Tavakkol-release.apk
      (`releases/latest/...` 200 → v1.4.7).
- [ ] Owner on-device check: ☰ opens the drawer and slides correctly (RTL/fa too), drawer →
      تنظیمات reaches Settings, Settings is locked while Protection is ON, Debug Log sits at the
      bottom of Home, installing v1.4.7 over v1.4.6 turns Protection AND Delay Mode off with the
      notice, Help shows 7 steps + the VPN note.

## v1.4.8 — Support Us sheet shows BOTH routes (inside Iran + outside Iran) (2026-11-14)

Owner's list:
1. Tapping «حمایت از ما» in the drawer opens ONE sheet with two clear options:
   a) «حمایت از حامیان داخل ایران» → ZarinPal link (placeholder `https://zarinp.al/yourlink`),
   b) «حمایت از حامیان خارج از کشور» → USDT (TRC20) `TANP1ibS4DsF2C1p1rBGAZ5MrGZyS5sUmU` + Copy.
2. Same clean look as the old DonateSheet; keep the owner's Persian thank-you text.
3. Bump 1.4.8 + hand over the git commands.

Decisions:
- No region "mode" any more: both blocks are visible at once (the old sheet opened one route at a
  time and the drawer hard-wired `openDonate('iran')`, so the crypto route was unreachable).
  `App.js` state is a plain `donateOpen` boolean; `Drawer.onSupport={openDonate}`.
- The ZarinPal constant now holds the owner's agreed placeholder, and `zarinpalLinkReady()` in
  `DonateSheet.js` refuses to open any URL still containing `yourlink` — the button stays visible
  and shows «لینک پرداخت داخلی هنوز تنظیم نشده است». Paste the real link in `src/defaults.js` and
  it goes live with no other change (still never invent a destination).
- Card is `maxHeight: 88%` + inner `ScrollView` so both blocks fit on short screens; Close row
  stays pinned under the scroll area. Wallet text is `selectable`; Copy uses expo-clipboard and
  flips the button to green «کپی شد».

Steps:
- [x] `src/components/DonateSheet.js` rewritten: title «حمایت از ما»، owner's thank-you paragraph،
      two bordered option cards (🏦 ZarinPal / 🪙 USDT TRC20), wallet box + Copy, Close.
- [x] `src/defaults.js`: `DONATION_ZARINPAL_URL = 'https://zarinp.al/yourlink'` + comment saying
      exactly where to paste the real link; wallet unchanged (validated address).
- [x] `App.js`: `donateMode` → `donateOpen` boolean, `openDonate()` takes no argument, Drawer
      `onSupport={openDonate}`, DonateSheet props lose `mode`.
- [x] i18n: 2 new keys ('Secure payment with ZarinPal.', 'Send USDT on the TRC20 network.') →
      226 UI strings / 277 entries.
- [x] Version 1.4.8 / versionCode 19 (app.json, package.json, package-lock, buildInfo),
      `version.json` → 1.4.8, `index.html` → ۱.۴.۸.
- [x] Verify: `npm run verify` green (bundle contains the placeholder link, the wallet address and
      the new strings); `npm run prebuild:android` → versionName 1.4.8 / versionCode 19;
      `android/` + `dist/` wiped.
- [x] SHIPPED 2026-11-14: commit `845c4de` → main + tag `v1.4.8`; CI runs 43570283627 (main) +
      43570293175 (tag) both SUCCESS → Release `Tavakkol v1.4.8`, `Tavakkol-release.apk` 35.3 MB
      (37,018,059 bytes) live at
      https://github.com/elyasyy23-lgtm/FocusBlocker/releases/download/v1.4.8/Tavakkol-release.apk
      (`releases/latest/...` 200 → v1.4.8). ZarinPal route still the guarded placeholder.
- [ ] Owner: replace `DONATION_ZARINPAL_URL` with the real ZarinPal link, then on-device check the
      sheet in fa + en (both cards visible, Copy turns green, Close works, Back closes).

## v1.4.9 — strict adult content lock + partner SMS stops the whole guard (2026-11-14)

Owner's list:
1. A THIRD blocking option in Settings — «قفل کامل محتوای بزرگسالان» (full adult content lock):
   one switch that adds a built-in adult keyword/domain list on top of the user's own lists.
   While Protection is ON it must LOCK ON — turning it off requires turning Protection off first.
2. Bug: the partner SMS turns Protection off but Delay Mode stays ON, so the guard is still
   "locked" behind the typed challenge. The SMS must end BOTH switches.
3. Bump 1.4.9 + hand over the git commands.

Decisions:
- The built-in list is INJECTED at match time (`AdultFilter` merged in `refreshConfig`), never
  copied into `keywords`/`domains` — the user's own lists stay exactly as typed, and switching the
  lock off leaves no residue.
- The OFF gate lives in NATIVE code (`setAdultLock(false)` throws while `FocusGuardStore.isEnabled`)
  — the same lesson as v1.4.3: a gate that trusts React state loses. Turning it ON is always
  allowed (a locked-on switch is the whole point).
- Adult hits are logged as `adult_detected` (separate from `keyword_detected`) so the debug log can
  tell which list fired; tapped-out toast says «محتوای بزرگسالان مسدود شد».
- Honest limit stated in the UI: the guard reads TEXT and URLs only — no on-device image/video
  classifier ships with the app, so the copy calls it a strong filter, not a detector.
- New store write `FocusGuardStore.deactivateGuard(ctx)` = Protection OFF + Delay Mode OFF in one
  edit. It is now the single body used by BOTH the partner SMS and the app-update reset.
- Settings is unreachable while Protection is ON (v1.4.5), so the adult switch can be turned ON
  before the guard goes on and can only come off after it is off — exactly the owner's rule.

Steps:
- [x] `AdultFilter.kt` (new object): English + Persian keyword list (whole-word matched, folded like
      the v1.2.0 matcher) and bare-host domain list (suffix matched), curated to avoid ambiguous
      hits.
- [x] `FocusGuardStore.kt`: `KEY_ADULT_LOCK` + `adultLock()`/`setAdultLock()`; new
      `deactivateGuard()` (Protection + Delay Mode in one write); `resetProtectionForUpdate` now
      delegates to it.
- [x] `RemoteSmsReceiver.kt`: reads both flags, calls `deactivateGuard()`, logs
      `remote_deactivated … Protection + Delay Mode`, notification copy updated; `remote_already_off`
      now means both were already off.
- [x] `FocusAccessibilityService.kt`: `adultPatterns` + `adultLock` fields, adult list merged into
      matching (`matchesKeyword` = user list OR adult list), `REASON_ADULT` + `adult_detected` log
      type, adult toast, `matchesPatterns()` extracted, one-shot `adult_lock_on` log on transition.
- [x] `FocusGuardModule.kt`: `adultLock`/`adultKeywordCount`/`adultDomainCount` in `getConfig`;
      `setAdultLock` AsyncFunction that refuses OFF while Protection is on + `reload()`.
- [x] `modules/focus-guard/index.js`: `EMPTY_CONFIG` fields + `setAdultLock()` bridge.
- [x] `src/screens/SettingsScreen.js`: new Section «قفل کامل محتوای بزرگسالان» before Stats — Switch,
      live native value, busy state, disabled once ON+Protection ON, native refusal translated.
- [x] `src/screens/HomeScreen.js`: one accent line under the switches when the lock is on, showing
      the built-in counts.
- [x] i18n: 12 new keys → 238 UI strings / 289 translations.
- [x] Version 1.4.9 / versionCode 20 (app.json, package.json, package-lock, buildInfo),
      `version.json` → 1.4.9, `index.html` → ۱.۴.۹.
- [x] Verify: check-i18n OK (238/289); `npm run verify` green (647 modules; bundle carries
      `setAdultLock`, the Settings section and the Home line — Persian strings are \u-escaped by
      Metro, so grep them via the escaped form); `npm run prebuild:android` → versionName 1.4.9 /
      versionCode 20; Kotlin brace/quote balance checked by script (Termux cannot compile Kotlin —
      the first CI run IS the compiler); `android/` + `dist/` wiped.
- [x] SHIPPED 2026-11-14: commit `14dcc7e` → main + tag `v1.4.9`; CI runs 43578559240 (main) +
      43578567196 (tag) both SUCCESS → Release `Tavakkol v1.4.9`, `Tavakkol-release.apk` 37,023,751
      bytes live at
      https://github.com/elyasyy23-lgtm/FocusBlocker/releases/download/v1.4.9/Tavakkol-release.apk
      (`releases/latest/...` 302 → v1.4.9).
- [ ] Owner on-device check: turn the adult lock ON, turn Protection ON → the switch is dead and the
      Settings screen is unreachable; typing an adult keyword/opening an adult site closes the app
      and the debug log shows `adult_detected (adult lock list)`; partner SMS turns Protection AND
      Delay Mode off (`remote_deactivated … Protection + Delay Mode`), and only then the adult lock
      can be switched off.

## v1.4.11 — device admin button · adult lock on Home · Persian-first (2026-11-14)

Owner's list (three messages, shipped as ONE release; v1.4.10 was folded into it):
1. Device admin section: the button must read exactly «تنظیمات مدیر» and open the phone's
   system "Device admin apps" page. Section, status pill («فعال») and everything else untouched.
2. Move the adult-content lock («قفل محتوای بزرگسالان») to the Home screen beside Delay Mode,
   and freeze it while Protection is ON — no ON, no OFF; the user must turn Protection off first.
3. Fresh install must start in Persian (فارسی); English still selectable in Settings.
4. Bump to v1.4.11 + hand over push/build commands.

Decisions:
- Device admin: new native `openDeviceAdminSettings` launches
  `Settings.ACTION_DEVICE_ADMIN_SETTINGS` (with a `ACTION_SECURITY_SETTINGS` fallback for odd
  ROMs). The in-app "Activate device admin" button is gone — activation now happens on Android's
  own page, which is exactly what was asked. The panic-lock button stays (only when the admin is
  active). Status pill and section copy unchanged.
- Adult lock gate hardened: `setAdultLock` now refuses BOTH directions while
  `FocusGuardStore.isEnabled`, not just OFF (v1.4.9 behaviour). The Home switch is also
  `disabled` in that state, so the guard cannot be weakened or widened mid-session.
- The adult lock is REMOVED from Settings (moved, not duplicated) together with its
  state/handler; the Settings section list is back to accessibility → device admin → keep-alive.
- Persian-first: `FocusGuardStore.language()` default flipped `"en"` → `"fa"` (stored value always
  wins, so English sticks once chosen); `EMPTY_CONFIG.language` and `App.js` initial `useState` are
  `'fa'` too, so even the first frames render Persian.

Steps:
- [x] `FocusGuardModule.kt`: `setAdultLock` refuses both directions while Protection is on;
      new `openDeviceAdminSettings` AsyncFunction.
- [x] `FocusGuardStore.kt`: `language()` default `"fa"` (comment records the owner decision).
- [x] `modules/focus-guard/index.js`: `openDeviceAdminSettings()` bridge, `EMPTY_CONFIG.language`
      → `'fa'`.
- [x] `src/screens/SettingsScreen.js`: device-admin button → «تنظیمات مدیر» opening the system page
      (`openDeviceAdminSettings` handler replaced `enableDeviceAdmin`); adult Section, state and
      handler removed.
- [x] `src/screens/HomeScreen.js`: third `switchCell` «قفل محتوای بزرگسالان» beside Delay Mode,
      disabled while `config.enabled`, hint «Locked while Protection is on» / On / Off; grid gap
      14 → 10 and `switchCell.minWidth: 0` so three cells fit.
- [x] `App.js`: `toggleAdultLock` handler (native refusal → localized message), `onToggleAdultLock`
      passed to Home, initial `lang` state `'fa'`.
- [x] i18n: 5 new keys → 234 UI strings / 294 translations.
- [x] Version 1.4.11 / versionCode 21 (app.json, package.json, package-lock, buildInfo),
      `version.json` → 1.4.11, `index.html` → ۱.۴.۱۱.
- [x] Verify: check-i18n OK (234/294); `npm run verify` green (bundle has `openDeviceAdminSettings`,
      `onToggleAdultLock`, the lock hint); `npm run prebuild:android` → versionName 1.4.11 /
      versionCode 21; Kotlin brace/quote balance checked; `android/` + `dist/` wiped.
- [x] SHIPPED 2026-11-14: commit `4ded987` → main + tag `v1.4.11`; BOTH runs FAILED in Kotlin:
      `Settings.ACTION_DEVICE_ADMIN_SETTINGS` does not exist (no such constant) →
      `Unresolved reference` at FocusGuardModule.kt:318. Fixed with the AOSP action string
      `Intent("android.settings.DEVICE_ADMIN_SETTINGS")` (+ security-settings fallback), commit
      `27d1638`; tag deleted + re-pushed on the fix. CI runs 43594355253 (main) + 43594360920
      (tag) both SUCCESS → Release `Tavakkol v1.4.11`, `Tavakkol-release.apk` 37,024,127 bytes live
      at https://github.com/elyasyy23-lgtm/FocusBlocker/releases/download/v1.4.11/Tavakkol-release.apk
      (`releases/latest/...` 302 → v1.4.11). Lesson: there is no `Settings.ACTION_*` constant for
      the device-admin list — use the literal action, or CI is the one that tells you.
- [ ] Owner on-device check: device-admin button says «تنظیمات مدیر» and lands on the system admin
      list; Protection ON freezes the adult switch in both directions; fresh install opens in
      Persian, and switching to English in Settings survives a restart.

## Handover commands (owner)

```bash
cd ~/storage/shared/ZYVO/session-20261110-133137/FocusBlocker
git add -A && git commit -m "v1.4.11: device admin system button, adult lock on Home, Persian-first"
git fetch origin && git rebase origin/main
git push origin main
git tag v1.4.11 && git push origin v1.4.11
```

## Site task — real download count (DONE 2026-11-14)

GOAL: `index.html` shows the real number of APK downloads from GitHub, plus the existing
"live users" decorative pill beside it, vanilla JS only.

- [x] Inspect `index.html` (fa/RTL, 388 lines, CTA at ~237, `.meta` at ~245, styles `.cta`/`.meta`).
- [x] CSS: `.stats` + `.stat` pill (surface/line/accent-deep, tabular-nums, `[hidden]` support),
      `.glow` dot with `livepulse` keyframe + reduced-motion off switch.
- [x] HTML: badges right under the CTA — `#downloads-badge` (starts `hidden`) and the
      «کاربر آنلاین» placeholder pill.
- [x] JS: fetch `releases/latest`, pick asset `Tavakkol-release.apk`, `download_count`,
      Persian digits via `toLocaleString('fa-IR')`, rAF count-up (eased) with reduced-motion
      fallback, silent catch (offline / 60-per-hour rate limit never shows a fake number),
      live-users drift every 4.2 s, clearly commented as a placeholder.
- [x] Verify: live API returned tag `v1.4.11`, `Tavakkol-release.apk` count 2; extracted the inline
      script → `node --check` OK; ran it in Node with stubbed `document`/`window` against the real
      API → badge unhidden and «۲»; HTML tag balance checked (div/section/span/p all balanced).
- [x] Pushed: commit `1b9c2b7` → main (`6f3faa6..1b9c2b7`). GitHub Pages re-served the page —
      `curl https://elyasyy23-lgtm.github.io/FocusBlocker/` now contains `downloads-badge` /
      `live-users`, and the live URL was opened on the phone for the owner.
- [ ] Owner visual check on the phone: badge shows «📥 ۲ بار دانلود شده» (Persian digits) and the
      live-users pill drifts on its own.
- Note: `download_count` is per release asset — a new upload next release starts at 0, and the
  asset name `Tavakkol-release.apk` is the only contract (`ASSET` in the inline script).

## v1.4.12 — adult lock own card · device Admin fixes (SHIPPED)

GOAL: (1) the adult lock leaves the Protection/Delay-Mode grid and gets its own card below the
Protection card, before the keyword section — hint text stays inside it and it still freezes while
Protection is ON; (2) device admin: remove the force-lock policy, remove the panic-lock button and
fix the system-settings intent so the button always lands somewhere useful; (3) version 1.4.12.

- [x] `HomeScreen.js` — third switch cell deleted from `switchGrid`; new `adultCard` (surface,
      border, radius 18) right under the hero card: title + state hint on one side, `Switch` on the
      other (`adultRow`/`adultRowRtl`), the built-in-counts line («… {{keywords}} کلمه و
      {{domains}} سایت …») inside the same card. `disabled={!isAvailable || config.enabled}`
      unchanged, native `setAdultLock` still refuses both directions while Protection is ON.
      Dead style `adultOn` replaced by `adultCard/adultRow/adultText/adultTitle/adultHint/
      adultSwitch/adultCounts`.
- [x] `res/xml/device_admin.xml` — `<force-lock />` REMOVED (`<uses-policies />` empty). The
      activation dialog no longer asks for screen-lock rights; blocking uninstall never needed a
      policy. Receiver doc comment updated.
- [x] `FocusGuardModule.kt` — `openDeviceAdminSettings` rewritten as a 4-step ladder that returns
      which screen opened: `android.settings.DEVICE_ADMIN_SETTINGS` → our own admin component
      (`DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN` + explanation; activation dialog when
      inactive, admin details + Deactivate when active) → `ACTION_SECURITY_SETTINGS` →
      `ACTION_SETTINGS` → `'none'`. `lockScreen` and `requestDeviceAdmin` AsyncFunctions deleted
      (both were force-lock/activation duplicates).
- [x] `modules/focus-guard/index.js` — `lockScreen` + `requestDeviceAdmin` exports deleted;
      `openDeviceAdminSettings()` resolves the step string ('none' without native).
- [x] `SettingsScreen.js` — `runPanicLock` + «Panic lock screen» button deleted; hint is now
      «Blocks uninstall only — no screen lock»; the handler turns the returned step into a message
      (component → tap Activate; security/settings → open «Device admin apps»; none → error).
- [x] `src/i18n.js` — 3 new keys, 6 dead keys removed (force-lock/panic/activation duplicates).
      check-i18n: 234 UI strings / 291 translations.
- [x] Version 1.4.12 / versionCode 22 (app.json, package.json, package-lock, buildInfo),
      `version.json` 1.4.12, `index.html` ۱.۴.۱۲.
- [x] Verified: check-i18n OK; `npm run verify` green (1.2 MB bundle contains
      `openDeviceAdminSettings`, `adultCard`, the new hint); `npm run prebuild:android` →
      versionName 1.4.12 / versionCode 22, app_name Tavakkol; three XML files parse; Kotlin
      brace/paren balance checked; `android/` + `dist/` wiped.

- [x] SHIPPED 2026-11-14: commit `fe87d45` → main + tag `v1.4.12`; CI 43598941927 (main) +
      43598946401 (tag) both SUCCESS (Gradle compiled the new ladder) → Release `Tavakkol v1.4.12`,
      `Tavakkol-release.apk` 37,023,319 bytes, `releases/latest/...` 302 → v1.4.12.

NOW: nothing pending — owner on-device check of the new card + the device-admin button.

```bash
cd ~/storage/shared/ZYVO/session-20261110-133137/FocusBlocker
git add -A && git commit -m "v1.4.12: adult lock own card, device admin ladder, no force-lock"
git fetch origin && git rebase origin/main
git push origin main
git tag v1.4.12 && git push origin v1.4.12
```

---

# v1.4.16 — live Service Status (2026-11-15)

GOAL (owner): the «وضعیت سرویس» indicator must show the REAL state — RED/«خاموش» the moment
MIUI/HyperOS stops the guard — instead of staying green on the stale system toggle. Then bump
to v1.4.16 and hand over the push/build commands.

- [x] Native: `FocusGuardModule.getConfig` returns `serviceRunning =
      FocusAccessibilityService.isRunning`; `EMPTY_CONFIG` gains `serviceRunning: false`.
- [x] App.js: `health` state + `refreshHealth()` (getServiceHealth) on mount / foreground, POLLED
      every 4 s while active; derived `serviceRunning`/`accessibilityEnabled` prefer health;
      `blockingReady` requires `serviceRunning`; props passed to Home + Settings.
- [x] HomeScreen: three-state Protection hint (green running / red stopped-by-system / red off),
      `switchHintOk` + `switchHintBad` styles.
- [x] SettingsScreen: StatusPill bound to `serviceRunning` («در حال اجرا» / «متوقف») + hint.
- [x] i18n +4 keys (235 strings / 295 translations).
- [x] Version 1.4.16 / code 26 (app.json, package.json, package-lock, buildInfo), version.json,
      index.html ۱.۴.۱۶ (fa + en).
- [x] Verified: check-i18n OK, `npm run verify` green (647 modules), prebuild 1.4.16 (26),
      autolinking OK, manifest parses, Kotlin balance 0/0, android/ + dist/ wiped.
- [ ] NOT pushed — owner runs the push/tag, then watches CI.

NOW: code complete + verified; waiting for the owner to push + tag v1.4.16.

```bash
cd ~/storage/shared/ZYVO/session-20261110-133137/FocusBlocker
git add -A && git commit -m "v1.4.16: live service status (real bound state, not system toggle)"
git fetch origin && git rebase origin/main
git push origin main
git tag v1.4.16 && git push origin v1.4.16
```

---

# v1.4.17 — update-URL version tag · Autostart card · clear Protection card (2026-11-15)

GOAL (owner, 3 items): (1) update prompt must not trigger Chrome's "Download file again?" —
add the version as a query param; (2) the «باز کردن تنظیمات اجرای خودکار» button must sit in its
own card styled exactly like the Service Status card, with a title «اجرای خودکار (Xiaomi)»;
(3) the Home Protection card must separate the stats line from the service-status line, give the
status a green dot, and make clear the switch belongs ONLY to Protection.

- [x] App.js: append `?v=<latestVersion>` to the download URL before opening it.
- [x] SettingsScreen: `cardBox` (surface/border 1/radius 18/padding 16) + title
      `Autostart ({{manufacturer}})` + button + setup text.
- [x] HomeScreen: `statusRow` + `statusDot` (green/red) + `statusText` as its own badge row;
      Protection switch caption `This switch only turns Protection on and off`.
- [x] i18n +2 keys (237 strings / 297 translations).
- [x] Version 1.4.17 / code 27 (app.json, package.json, package-lock, buildInfo), version.json,
      index.html ۱.۴.۱۷ (fa + en).
- [x] Verified: check-i18n OK, `npm run verify` green, prebuild 1.4.17 (27), android/ + dist/ wiped.
- [x] SHIPPED 2026-11-15 — commit `4bd8b33` → main + tag `v1.4.17`; CI 43686358371 (main)
      + 43686361522 (tag) both SUCCESS; Release `Tavakkol v1.4.17`, apk 37,027,063 bytes;
      `releases/latest/...` 302 → v1.4.17; Pages version.json 1.4.17.

NOW: DONE + shipped. Pending owner on-device check (no re-download warning, autostart card,
Protection card layout).

```bash
cd ~/storage/shared/ZYVO/session-20261110-133137/FocusBlocker
git add -A && git commit -m "v1.4.17: update-URL version tag, autostart card, clearer Protection card"
git fetch origin && git rebase origin/main
git push origin main
git tag v1.4.17 && git push origin v1.4.17
```

---

# v1.4.18 — Autostart own card + green reminder switch (2026-11-15)

GOAL (owner): modify ONLY the «اجرای خودکار (Xiaomi)» block — never touch «زنده‌نگه‌داشتن»
(Keep-alive). (1) make it a completely separate card with its own border/background; (2) add a
green toggle inside the card next to the title; (3) the toggle reflects the real Autostart status
if readable, else stores the user's own preference; (4) keep the vendor button and the setup text
inside the new card.

- [x] Move the block OUT of the Keep-alive `<Section>` into a standalone `cardBox` sibling
      (Keep-alive section otherwise untouched).
- [x] Green `Switch` on the title row (accent #4ADE80), RTL-aware.
- [x] Native pref `autostart` (FocusGuardStore) + `getConfig` field + `setAutostart` AsyncFunction
      + JS `setAutostart` + `EMPTY_CONFIG.autostart`. Android has no API to read the OEM autostart
      switch → the toggle is an honest user-set reminder.
- [x] `SettingsScreen`: `autostartOn` state (seeded from config, re-synced), optimistic
      `toggleAutostart` with revert-on-failure; button + setup text kept inside the card.
- [x] i18n +3 keys (240 strings / 300 translations).
- [x] Version 1.4.18 / code 28 (app.json, package.json, package-lock, buildInfo), version.json,
      index.html ۱.۴.۱۸ (fa ×3 + en ×3).
- [x] Verified: check-i18n OK, `npm run verify` green (647 modules), prebuild 1.4.18 (28),
      app_name Tavakkol, manifest parses, android/ + dist/ wiped.
- [ ] NOT pushed — owner runs the push/tag.

NOW: code complete + verified; waiting for the owner to push + tag v1.4.18.

```bash
cd ~/storage/shared/ZYVO/session-20261110-133137/FocusBlocker
git add -A && git commit -m "v1.4.18: Autostart own card with a green reminder switch"
git fetch origin && git rebase origin/main
git push origin main
git tag v1.4.18 && git push origin v1.4.18
```

---

# v1.4.19 — Autostart card: live status pill + boot test, switch removed (2026-11-15)

GOAL (owner): the «اجرای خودکار (Xiaomi)» card stays completely independent; REMOVE the manual
green toggle; show instead (a) a live status pill exactly like the «وضعیت سرویس» card — green
«در حال اجرا» / red «متوقف» — driven by the REAL foreground-service status, and (b) a boot-test
line «سیستم توکل را پس از آخرین ریاستارت خودکار اجرا کرد ✓ [زمان]» or «✗ — اجرای خودکار را روشن
کنید». Keep the «باز کردن تنظیمات اجرای خودکار» button and the setup text inside the card.
NOTE: v1.4.18 was never committed, so this single diff ships v1.4.17 → v1.4.19 (the v1.4.18 switch
is introduced and removed inside the same change; its sibling-card layout is what survives).

- [x] Delete the switch everywhere: `autostartOn`/`autostartBusy`/`toggleAutostart` (SettingsScreen),
      `KEY_AUTOSTART`/`autostart()`/`setAutostart()` (FocusGuardStore.kt), `config.put("autostart")` +
      `AsyncFunction("setAutostart")` (FocusGuardModule.kt), `EMPTY_CONFIG.autostart` + the JS
      `setAutostart()` bridge (index.js), the 3 reminder strings (i18n.js).
- [x] Live pill from the real foreground service: `StatusPill active={health.foregroundActive}` with
      `Running`/`Stopped`; SettingsScreen's `getServiceHealth()` read is now polled every 4 s.
- [x] Boot test (measured, not guessed): `recordBootBroadcast()` on a REAL boot broadcast
      (BOOT_COMPLETED / QUICKBOOT_POWERON — never an alarm tick or MY_PACKAGE_REPLACED) writes
      `boot_broadcast_at`; `currentBootAt()` derives the current boot from `elapsedRealtime`;
      `getServiceHealth` returns `bootAt` + `bootBroadcastAt`; JS compares (10 min back / 60 min
      forward window) → ✓ with the boot time, or «✗ — اجرای خودکار را روشن کنید», or the honest
      not-checked-yet state when no boot has ever been seen.
- [x] `formatClock()` helper in `src/utils/debugLog.js`; `formatNumber(..., lang)` → «۱۲:۳۴» in fa.
- [x] i18n 241 strings / 301 translations (+4, −3).
- [x] Version 1.4.19 / code 29 (app.json, package.json, package-lock ×2, buildInfo), version.json,
      index.html ۱.۴.۱۹ (fa ×3 + en ×3).
- [x] Verified: check-i18n OK, `npm run verify` green (647 modules, bundle has `bootBroadcastAt` /
      `bootAt` / `formatClock` / the ✓ line), prebuild 1.4.19 (29), app_name Tavakkol, both manifests
      parse, Kotlin brace/paren balance 0/0, no stale `autostart` refs, android/ + dist/ wiped.
- [ ] NOT pushed — owner runs the push/tag.

NOW: code complete + verified; waiting for the owner to push + tag v1.4.19.

```bash
cd ~/storage/shared/ZYVO/session-20261110-133137/FocusBlocker
git add -A && git commit -m "v1.4.19: Autostart live status pill + boot test (switch removed)"
git fetch origin && git rebase origin/main
git push origin main
git tag v1.4.19 && git push origin v1.4.19
```

SHIPPED 2026-11-15: commit `8690afb` → main + tag `v1.4.19`; CI 43693585620 (main) + 43693608966
(tag) both SUCCESS → Release `Tavakkol v1.4.19` live, `Tavakkol-release.apk` 37,029,139 bytes
(`releases/latest/...` 302 → v1.4.19, Pages `version.json` = 1.4.19).

---

## TASK — v1.4.20 (2026-11-15)
GOAL: two owner fixes — (1) the website download URL must carry a unique `?v=<version>` so Chrome
stops showing "Download file again?"; (2) the Autostart status pill must be REAL-TIME (native
service check + 3 s polling), flipping to «متوقف» immediately when the guard is dead.

- [x] FIX 2 native: `runningServiceState()` (ActivityManager) + `getServiceHealth` rewrite +
      heartbeat-freshness fallback (75 s) + `systemCheck` field; `EMPTY_HEALTH.systemCheck`.
- [x] FIX 2 JS: poll 4000 → 3000 ms in App.js + SettingsScreen.js; DebugLogSection health line
      shows the source (`checked via {{source}}`).
- [x] FIX 1 web: `id="apk-cta"` + `versionedUrl(base, tag)` + releases-API rewrite of the href.
- [x] i18n +3 keys (244 strings / 304 translations).
- [x] Version 1.4.20 / code 30 (app.json, package.json, package-lock ×2, buildInfo), version.json,
      index.html ۱.۴.۲۰ (fa ×3 + en ×3).
- [x] Verified: check-i18n OK, `npm run verify` green (bundle has `systemCheck` / `checked via` /
      `watchdogForeground` / two `setInterval(...,3000)`), prebuild 1.4.20 (30), app_name Tavakkol,
      manifests parse, index.html JS+JSON-LD parse, tag balance OK, Kotlin balance 0/0, android/ +
      dist/ wiped.
- [x] SHIPPED 2026-11-15: commit `f4ed478` → main + tag `v1.4.20`; CI 43698767433 (main) +
      43698789262 (tag) both SUCCESS → Release `Tavakkol v1.4.20` live, `Tavakkol-release.apk`
      37,029,387 bytes (`releases/latest/...` 302 → v1.4.20, Pages `version.json` = 1.4.20).

NOW: SHIPPED. Pending owner on-device check.

```bash
cd ~/storage/shared/ZYVO/session-20261110-133137/FocusBlocker
git add -A && git commit -m "v1.4.20: real-time service-status polling + unique download URL"
git fetch origin && git rebase origin/main
git push origin main
git tag v1.4.20 && git push origin v1.4.20
```

---

# v1.4.21 — APK signed with v1 + v2 + v3 schemes (2026-11-15)

GOAL (owner): the downloaded v1.4.20 APK fails to install on the phone with «Package appears to be
invalid». Triage proved the artifact is valid and the signing key never changed (same cert SHA-256
on v1.4.9 / v1.4.16 / v1.4.19 / v1.4.20). Owner chose the hardened rebuild: sign the APK with
**v1 + v2 + v3** schemes (the documented fix for OEM installers that reject v2-only APKs), ship it,
and hand over the exact SHA-256 so the owner can verify the download.

- [x] Triage (artifact side, all clean): cert digest identical across releases → key unchanged;
      v2-only signature; no `testOnly`/`debuggable`; minSdk 24 / targetSdk 36 / compileSdk 37;
      arm64-v8a + armeabi-v7a; `resources.arsc` stored + 4-aligned; native libs 16 KB-aligned;
      `unzip -t` + `zipalign` clean; `releases/latest/...` byte-identical to the tag asset.
- [x] `plugins/withSigningSchemes.js` (new): `withAppBuildGradle` injects `enableV1Signing true`,
      `enableV2Signing true`, `enableV3Signing true` after `keyPassword 'android'` in
      `signingConfigs.debug` (the block the `release` buildType reuses). Idempotent + anchor guard.
- [x] `app.json` → `plugins: ["expo-audio", "./plugins/withSigningSchemes"]`; version 1.4.21 /
      versionCode 31.
- [x] Version 1.4.21 / code 31 everywhere (app.json, package.json, package-lock ×2, buildInfo),
      `version.json` 1.4.21, `index.html` ۱.۴.۲۱ (fa ×3 + en ×3).
- [x] Verified: `npx expo prebuild --platform android --clean --no-install` shows the three flags in
      `signingConfigs.debug` + versionCode 31 / versionName 1.4.21; check-i18n OK (244/304);
      `npm run verify` green (1.2 MB bundle); `android/` + `dist/` wiped. Kotlin/AGP compile in CI.
- [x] Push main + tag v1.4.21, watch BOTH CI runs to green.
- [x] Download the release APK → `apksigner verify --min-sdk-version 23 --verbose` reports
      v1 + v2 + v3 true (plain `verify` says v1 false because minSdk 24 skips the v1 check — see
      AGENTS.md) → SHA-256 reported to the owner.

```bash
cd ~/storage/shared/ZYVO/session-20261110-133137/FocusBlocker
git add -A && git commit -m "v1.4.21: sign APK with v1+v2+v3 schemes (config plugin)"
git fetch origin && git rebase origin/main
git push origin main
git tag v1.4.21 && git push origin v1.4.21
```

NOW: SHIPPED — commit `6ff7549`, CI 43704628263 (main) + 43704639127 (tag) SUCCESS, Release
`Tavakkol v1.4.21` live, `Tavakkol-release.apk` 37,089,200 bytes, sha256
`532ecc59d306cb1eb70d2d24aa1b6980203f52cacd4ed2667e757d93bbcc8e6e`, v1+v2+v3 confirmed, cert
unchanged. 2026-11-21 APK test: central-site APK (NOT the WIP build) verified at the same sha256,
package `com.focusblocker.app` v1.4.21/code 31, installed base.apk byte-identical, opener launched
(`TERMUX_OPEN_RC=0`). Historical note only: the earlier Protection ON/OFF check did not by itself
authorize WIP ship actions. On 2026-11-21 the owner explicitly approved final build/publication of
this WIP and requested `v1.4.23` plus exact git commands; one final production build is now the path.

---

# SITE TASK — "app store" upgrade (2026-11-16)

GOAL: make the GitHub Pages site behave like an app store (APKPure-like): header search, richer
app cards with a prominent Download button, a detail page with a screenshot rail and a technical
info table carrying the real SHA-256. No APK build involved.

## Steps
- [x] Read the release facts (tag v1.6.0, published 2026-11-16, 51,374,968 B, sha256 ccee6836…).
- [x] Engine: `assets/i18n.js` supports `data-i18n-placeholder`.
- [x] Header: search pill (icon + input + clear), split header into `.head-left` / `.search` / `.head-right`.
- [x] Home cards: icon, name, developer, free badge, description, version/size/OS chips,
      full-width primary Download + ghost Details.
- [x] Search filter: every card carries `data-search` (fa + en keywords); token AND match;
      Persian/Arabic folding; empty state + clear; grid collapses when nothing matches.
- [x] Detail hero: 126px icon, h1, developer line, pills, big download CTA, version/size meta.
- [x] Screenshot rail: 5 phone-aspect placeholders, horizontal scroll + snap, swipe hint.
- [x] "About the app": 3 real paragraphs + checklist panel.
- [x] Technical table: version / size / last updated / package / Android / SHA-256 + copy button.
- [x] Back-to-home link kept at the top of the detail page.
- [x] Verify: key coverage `missing: []` both pages, 9 inline scripts `node --check`, JSON-LD parse,
      every used class has a rule, 38-check linkedom behavioural test (search, i18n, hash, copy).
- [x] Commit → rebase → push → Pages built → live byte check (site v2/v3 shipped earlier on `main`).

## Decisions
- No fake ratings/download counts: only measured facts (size and hash come from the release API).
- Screenshots are honest placeholders ("به‌زودی") — no mocked-up app UI.
- The hash is the release asset's own `digest`, so a visitor can verify the downloaded file.

---

# APP TASK — Adult lock 500+ domains + Blocked Websites parser (2026-11-21, FINAL RELEASE APPROVED)

GOAL (owner): upgrade Tawakkul Adult Content Lock with a maintainable 500+ unique adult-domain database (Iranian/Persian first, then international; mirrors/subdomains; deduplicated; no false positives) and improve Blocked Websites so one field accepts comma/space/newline-separated domains, validates/deduplicates them, saves all valid domains with one tap, and shows removable tags plus a total count.

Decision: owner approved implementation on 2026-11-21, then explicitly approved final build/publication on 2026-11-21 with target `v1.4.23` and requested exact git commands. Source edits, version bump, and post-bump local verification are complete. No intermediate/repeated test APKs; one final production CI build is the release path.

## Steps
- [x] Read project `AGENTS.md`; found real paths (`src/components/Drawer.js`, not `AppDrawer.js`).
- [x] Loaded skills: `expo-local-module-kotlin-ci`, `ui-ux-pro-max`.
- [x] Inspected `AdultFilter.kt` (72 lines): initial `KEYWORDS` + `DOMAINS` lists extracted; initial `DOMAINS` = 54 unique entries (old "46" report was wrong). Final WIP now has 551 unique entries.
- [x] Inspected `FocusAccessibilityService.kt`: `refreshConfig()` merges user domains with `AdultFilter.DOMAINS` when adultLock is on; `blockedHostIn()` extracts host with `HOST_PATTERN`, normalizes it, then suffix-matches `host == domain || host.endsWith(".$domain")`.
- [x] Inspected `FocusGuardStore.kt`: `KEY_DOMAINS = "blocked_domains"`, JSON-array persistence, `LinkedHashSet` dedupe, `normalizeDomain()` strips scheme/path/port/www/trailing dot and requires a dot.
- [x] Inspected `FocusGuardModule.kt` / `modules/focus-guard/index.js`: `setDomains()` bridge path and config fields `domains`, `adultLock`, `adultKeywordCount`, `adultDomainCount`.
- [x] Inspected `App.js`: `normalizeDomain()`, `domainsText`, `domainsDirtyRef`, `saveDomains()` (currently splits only on comma/newline), `domainsPreview`, `domainsSaved`, HomeScreen props.
- [x] Inspected `HomeScreen.js`: Blocked Websites TextInput, preview chips, save button; chips currently have no remove handler.
- [x] Inspected `src/i18n.js` strings for blocked domains/save actions.
- [x] Report implementation plan and get owner approval.
- [x] Build/update 500+ unique domain database; integrate into `AdultFilter.kt` (551 unique domains, verified).
- [x] Implement multi-separator parser, validation, dedupe, removable tags, total count. `App.js` helpers, `parsedDomains`, shared-parser `saveDomains()`, `removeDomain`, preview/saved state, `HomeScreen.js`, `src/components/ui.js`, and i18n are complete.
- [x] Validate locally:
  - `node scripts/check-i18n.js` → `i18n OK — 247 UI strings, 308 translations`.
  - `node "$TMPDIR/zyvo/focus-parser-test.mjs"` → `PARSER_OK domains=551 unique=551 first=persiankitty.com last=zooxhamster.com` plus mixed-separator/dedupe/invalid/`sameDomainList`/adult-domain assertions.
  - `CI=1 npm run verify` after version bump → `Android Bundled 10833ms index.js (647 modules)`, 2 assets, `index-73d732f02d3d21ae7e012affac0d3cad.js` (1.2 MB), `Exported: dist`.
  - `npm run prebuild:android` after version bump → cleared/created native dir, `package.json | no changes`, `Finished prebuild`, generated `versionCode 33` / `versionName "1.4.23"` and v1/v2/v3 signing flags; generated `android/` + `dist/` were removed afterward.
  - `git status --short && git diff --check` → no whitespace errors; current modified set is 12 release files (`AGENTS.md`, `TASK.md`, `App.js`, `app.json`, `package.json`, `package-lock.json`, `src/buildInfo.js`, `version.json`, `AdultFilter.kt`, `src/components/ui.js`, `src/i18n.js`, `src/screens/HomeScreen.js`).
- [x] Lint/typecheck gap documented honestly: no `.eslintrc*`, no `eslint.config.*`, no `tsconfig*.json`, and no `typescript` / `eslint` / `eslint-config-expo` installed. `npx tsc --noEmit` fails with `This is not the tsc command you are looking for`; `node --check` cannot parse JSX. No tooling added in this WIP.
- [x] Historical compiled APK test (2026-11-21): owner separately approved a NON-WIP v1.4.21 APK to verify Protection ON/OFF. Central-site APK downloaded, size+sha256 verified, installed package proven byte-identical, installer opener launched (`TERMUX_OPEN_RC=0`). This APK does NOT include the WIP parser changes.
  - [x] Final approval recorded 2026-11-21: owner explicitly approved final build/publication, target `v1.4.23`, and requested exact git commands. Historical APK-test gate is superseded; still NO intermediate/repeated test APKs — one final production CI build after owner-run commands.

## Key decisions
- Use existing `AdultFilter.kt` structure and `FocusGuardStore.normalizeDomain()` semantics; do not invent a second storage path.
- Keep adult lock additive: only merge built-in domains when `adultLock` is on; never rewrite the user's own keyword/domain prefs.
- Keep bare-host suffix matching; reject invalid/ambiguous domains to avoid blocking legitimate sites.
- Use `CI=1 npm run verify` (Metro export) as the JSX syntax gate; plain `node --check` is only for plain JS scripts such as `scripts/check-i18n.js`.
- Do not add ESLint/TypeScript tooling during this WIP; no config/tooling exists, and adding it would exceed the approved scope. Report the gap instead of faking a pass.
- Kotlin compiles only in CI on this phone; Termux validation is i18n + headless parser tests + Metro bundle + prebuild. One final WIP CI build follows the owner-run git commands. The compiled v1.4.21 APK test is historical, separate, and does NOT include WIP changes.
- No intermediate/repeated test APKs: the final WIP APK must be a single production-ready build after the owner-run git commands.

NOW: final approval recorded; source edits, version bump to `v1.4.23`/code 33, and local verification are complete. Remaining work: reconcile stale approval wording in docs, then hand the owner exact git commit/push/tag and site-manifest commands. No intermediate/repeated test APKs; one final production CI build follows owner-run commands.

---

# APP TASK — post-release hub handoff + health off-main-thread (2026-11-22, SHIPPED TO GIT)

GOAL: after the approved hub publication, ship the approved app-side fixes in the same `v1.4.23` release, verify the rebuilt APK, and update the hub mirror only if the APK bytes changed.

## Steps
- [x] Owner-approved scope (`1 YES / 2 A`): hub commit+push+live verify and app rebuild/re-tag with service-health off main thread.
- [x] Hub commit/push: `0540378 Add Tavakkol v1.4.23 to central hub` pushed to `elyasyy-apps` main with only `index.html`, `sitemap.xml`, `version.json`, `tavakkol.html`, `Tavakkol-release.apk`.
- [x] Hub live verified: `/` 21113 B, `tavakkol.html` 36074 B, `version.json` 195 B, `sitemap.xml` 1266 B, APK 37093105 B, head/tail hashes match local.
- [x] Hub gate suite: `HUB_OK cards=4 i18n=45 repos=4`, `TAVAKKOL_PAGE_OK keys=115 used=112 scripts=5 apk_ctas=3`, `STAGING_OK i18n_keys=461 scripts=27`, `REDIRECTS_OK 62/62`, `bash -n ~/watch-tavakkol.sh` OK.
- [x] App source patched: `App.js` update checker uses central `pageUrl` only, exact alert wording, `openUpdatePage`; `src/defaults.js` `APP_SHARE_URL` central; `src/i18n.js` Persian without ZWNJ in `بروزرسانی`; `FocusGuardModule.kt` `getServiceHealth()` wrapped in `withContext(Dispatchers.Default)`.
- [x] Local gates: check-i18n 247/308; parser regression 551 unique domains; `CI=1 npm run verify` 647 modules / 1.2 MB bundle; `git diff --check` clean; lint/typecheck unavailable and documented.
- [x] App commit/push/tag: `8df48d7 Tavakkol v1.4.23: central hub update flow and health off main thread` pushed to FocusBlocker main (`97abe51..8df48d7`); `v1.4.23` force-moved from `eba54ac` to `8df48d7` and force-pushed under approval.
- [ ] Watch CI for the new `android-release.yml` runs on main + forced tag; primary target is the tag run publishing the release asset.
- [ ] Download + verify rebuilt `Tavakkol-release.apk` (size + sha256).
- [ ] Compare rebuilt APK hash with original hub APK `4db1a986d2810a97f11ad20b029394338401cd57965abdc85f34d5e306982b35`; update hub files only if changed, re-run gates, re-push, live verify.
- [ ] Final handoff with commit/tag/CI IDs/APK hash/hub status.

## Decisions
- Keep tag `v1.4.23` and force-move it to the amended source, per owner approval; no new version number.
- `updateInfo.url` stores central `pageUrl`; no `downloadUrl`, no `?v=` on page URLs.
- No hub changes after app commit unless the rebuilt APK hash differs.
- No lint/typecheck tooling added; Metro export + i18n + parser + CI Kotlin compile are the gates.

NOW: app commit/tag are pushed; CI watch and APK verification are next.

## v1.4.25 — bestiality coverage (2026-11-25)
Goal: the built-in adult list must actually cover bestiality/zoophilia, not just generic porn.
- [x] Evidence: 6 bestiality hosts were already present (`animalpornxxxsexvideos.club`, `animalxnxx.top`, `animalxvideos.net`, `animalyouporn.com`, `petsexvideos.com`, `zoo-xvideos.com`); keyword layer had NONE.
- [x] Iranian check: `rg -o '"[a-z0-9.-]+\.ir"' AdultFilter.kt` → 0 `.ir` domains; only Iran-named host is `persiankitty.com`. No Persian bestiality keyword existed.
- [x] Source: StevenBlack/hosts porn extension (MIT) pulled to `$TMPDIR/sb-porn.hosts` (157,973 entries) → filtered by explicit act tokens.
- [x] `AdultFilter.DOMAINS`: +258 curated bestiality hosts in a `BESTIALITY_START/END` block (551 → 809, 0 duplicates, no `www.`, no deep aggregator subdomains).
- [x] `AdultFilter.KEYWORDS`: +13 English phrases (`bestiality`, `beastiality`, `zoophilia`, `zoophil`, `zoosex`, `zooporn`, `animal sex`, `animal porn`, `sex with animals`, `zoo porn`, `zoo sex`, `dog sex`, `horse sex`, `barn porn`) and +3 Persian (`حیوان‌بازی`, `حیوان‌خواهی`, `زوفیلیا`) — «سکس» already covered every «سکس ...» phrase.
- [x] False-positive guard: no bare `animal`/`dog`/`horse`/`zoo`/`حیوان`/`سگ`/`اسب` keyword; those words only match inside domains.
- [x] `tests/adult-domains.test.mjs`: second test asserts ≥150 bestiality-family domains, 5 named hosts, the keyword set, and the bare-word ban (comment lines excluded from keyword parsing). 2/2 pass.
- [x] Gates: check-i18n 247/308, `CI=1 npm run verify` 1.2 MB bundle, prebuild → versionCode 34 / versionName 1.4.25, manifests parse, `git diff --check` clean, `android/`+`dist/` wiped.
- [x] Version identity 1.4.23/code 33 → **1.4.25/code 34** in `app.json`, `package.json`, `package-lock.json`, `src/buildInfo.js`, `version.json`.
- [ ] Owner runs commit/push/tag → CI publishes `Tavakkol-release.apk`; then download + verify + central hub update.

NOW: v1.4.25 code+version are ready and green locally; owner-run git commands are the handoff.

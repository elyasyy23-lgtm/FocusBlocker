package com.focusblocker.guard

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import java.util.Locale

/**
 * The actual guard. It lives in Kotlin (not in JS) on purpose: an accessibility
 * service is bound by the Android system and keeps running while the app is in the
 * background, while a React Native JS timer is throttled or killed with the app.
 *
 * Two jobs, both driven by SharedPreferences so React Native never has to be alive:
 *
 * 1. Keyword guard — text that CHANGES on screen is compared with the block
 *    list: input fields (EditText / AutoCompleteTextView, e.g. the Google or
 *    Chrome search bar) and, since v1.1.2, any other view whose text just
 *    changed (TYPE_VIEW_TEXT_CHANGED), which is what catches the Google search
 *    widget and chat messages in Telegram/Rubika. A hit presses BACK
 *    immediately, which closes the keyboard and drops the search/chat.
 * 2. Domain guard — inside a browser (or any window that exposes an address bar,
 *    which also covers Chrome Custom Tabs) the URL is read from the address-bar
 *    node and compared with the blocked-domain list. A hit presses BACK
 *    immediately; if the site is still on screen after that, BACK again and then
 *    HOME so the browser really closes.
 *
 * Since v1.1.4 the keep-alive is a separate START_STICKY watchdog service
 * (GuardWatchdogService) that owns the persistent notification: this service is
 * only ever started by the system, so nothing brought it back after a kill.
 * The watchdog can be restarted by Android itself, by a 15-minute alarm, by a
 * persisted job or by the boot receiver — and starting it brings this process
 * back up, which is what makes the system rebind the guard. The old behaviour
 * (this service promoting itself to the foreground) stays as a fallback for the
 * case where the watchdog start is refused.
 */
class FocusAccessibilityService : AccessibilityService() {

  companion object {
    private const val TAG = "FocusBlocker"
    private const val BLOCK_COOLDOWN_MS = 900L
    private const val SCAN_INTERVAL_MS = 350L
    private const val MAX_DEPTH = 40
    private const val FULL_SCAN_MAX_DEPTH = 18
    /**
     * v1.4.34: candidate browsers that host a WebView read deeper than the
     * generic unknown-browser cap. Measured on a live Google results page in an
     * unknown browser: every blocked word/domain text sat at accessibility
     * depth 24-29, so FULL_SCAN_MAX_DEPTH = 18 structurally could never see it
     * (only the page title at depth 15 and "Search Results" at 18 were read).
     * 30 covers the measured 29 with one level of margin; non-WebView candidates
     * keep the cheap 18-cap.
     */
    private const val FULL_SCAN_MAX_DEPTH_WEBVIEW = 30
    /**
     * v1.4.35: depth the candidate probe must reach before a browser is
     * classified. Measured on the unknown-browser page that v1.4.34 still did
     * not block: the WebView node sits at depth 12-13 and the top-bar title
     * (`main_title_url`) at depth 15. A probe capped at depth 10 saw none of
     * them -> score 0 -> never even classified as a browser candidate -> the
     * full scan never ran. 16 covers both signals with margin; maxNodes=140
     * still bounds the walk (~60 nodes to reach depth 15 in that tree).
     */
    private const val PROBE_MAX_DEPTH = 16
    private const val MAX_NODES = 600
    private const val CANDIDATE_MAX_NODES = 600
    private const val WINDOW_MAX_NODES = 150
    private const val MAX_WINDOWS = 3
    private const val MAX_WINDOW_TOTAL_NODES = 450
    /** Strict lock (v1.3.1): how often the system pages are re-inspected. */
    private const val STRICT_SCAN_MS = 500L
    private const val STRICT_MAX_NODES = 220
    private const val STRICT_MAX_DEPTH = 14

    /** Apps that host Android Settings (AOSP + the usual OEM skins). */
    private val SETTINGS_PACKAGES = setOf(
      "com.android.settings",
      "com.android.settings.intelligence",
      "com.miui.securitycenter",
      "com.samsung.android.settings",
      "com.oplus.settings",
      "com.coloros.settings",
      "com.vivo.settings"
    )

    /** Text that identifies the "Device admin apps" page. */
    private val ADMIN_PAGE_TOKENS = arrayOf(
      "device admin",
      "device administrator",
      "device admin apps",
      "مدیر دستگاه",
      "مدیران دستگاه",
      "برنامه‌های مدیر دستگاه",
      "برنامه‌های مدیریت دستگاه"
    )

    /**
     * v1.3.2: the Settings ACTIVITY name is a far stronger signal than the
     * page text — Android Settings opens these screens as
     * `Settings$DeviceAdminSettingsActivity` / `Settings$DeviceAdminAddActivity`
     * on AOSP and every OEM skin (MIUI keeps the same class names). Matched
     * lowercase-contains so `device_admin` spellings also land.
     */
    private val ADMIN_ACTIVITY_TOKENS = arrayOf("deviceadmin", "device_admin")

    /**
     * v1.3.2: after the first Back, if the same admin page is still on screen
     * (some OEM builds ignore a single Back on a nested Settings screen) press
     * Back again — and after MAX_ADMIN_BACKS, go Home so the page cannot be
     * reached at all. The counter resets once the page stays away for a while.
     */
    private const val ADMIN_BACK_WINDOW_MS = 6000L
    private const val MAX_ADMIN_BACKS = 3

    /** Text that identifies OUR app on a Settings page. */
    private val OUR_PAGE_TOKENS = arrayOf("tavakkol", "توکل", "com.focusblocker.app")

    /** Text that only the "force stop / uninstall" page shows. */
    private val DANGER_TOKENS = arrayOf(
      "force stop",
      "uninstall",
      "توقف اجباری",
      "حذف برنامه"
    )

    /**
     * Our service label, exactly as shipped in
     * res/values/strings.xml and res/values-fa/strings.xml. The label appears
     * on the Accessibility services LIST too, so it is never the only signal —
     * see [isOurServiceDetailPage].
     */
    private val OUR_SERVICE_LABELS = arrayOf(
      "Tavakkol guard (keywords + domains)",
      "محافظ توکل (کلمه‌ها و سایت‌ها)"
    )

    /**
     * The services LIST header ("Downloaded apps" / «برنامه‌های
     * بارگیری‌شده»). That page shows our label as a row but never a detail
     * row, and the user must be able to open/close the list freely.
     */
    private val LIST_PAGE_TOKENS = arrayOf(
      "downloaded apps",
      "برنامه‌های بارگیری‌شده"
    )

    private const val RECHECK_DELAY_MS = 800L
    private const val MAX_RECHECKS = 3

    private const val REASON_KEYWORD = "keyword"
    private const val REASON_DOMAIN = "domain"
    /** v1.4.9: a hit from the built-in Strict Adult Content Lock list. */
    private const val REASON_ADULT = "adult"

    private const val NOTIFICATION_ID = 44
    private const val NOTIFICATION_CHANNEL = "focus_guard_status"

    /**
     * How long the watchdog gets to post its notification before this service
     * falls back to promoting itself (the v1.1.2 behaviour). startForegroundService
     * is asynchronous, so the check has to wait one tick.
     */
    private const val WATCHDOG_ATTACH_DELAY_MS = 1200L

    /**
     * Our own application id (app.json -> expo.android.package). Kept as a
     * constant *and* compared with Context.packageName, so the setup screen is
     * ignored even if the event/root reports the package in a different casing
     * or the id changes between a dev build and a release build.
     */
    private const val APP_PACKAGE_NAME = "com.focusblocker.app"

    private val WHITESPACE = Regex("\\s+")

    /** Zero-width non-joiner / joiner as they appear inside Persian words. */
    private const val ZWNJ = '\u200C'
    private const val ZWJ = '\u200D'

    /**
     * Character classes that count as "inside a word" for the whole-word rule
     * (v1.2.0). Letters and digits are word characters; punctuation, spaces and
     * emoji are boundaries. `\p{L}` covers Persian/Arabic letters too.
     */
    private const val WORD_CHAR = "[\\p{L}\\p{N}]"

    /** Host inside any text the address bar exposes ("https://www.facebook.com/"). */
    private val HOST_PATTERN = Regex(
      "(?i)\\b((?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,24})(?::\\d{2,5})?"
    )

    /** Resource-id fragments used by browser address bars. */
    private val URL_BAR_HINTS = arrayOf(
      "url_bar",
      "urlbar",
      "omnibox",
      "address_bar",
      "addressbar",
      "location_bar",
      "locationbar",
      "edit_url",
      // v1.4.34: unknown browsers (e.g. Web Browser Lite) show the current
      // page in a top-bar TextView whose id is `..._title_url` — it carries a
      // real URL when one is shown, so it must count as a URL bar.
      "title_url"
    )

    private val TEXT_FIELD_CLASSES = setOf(
      "android.widget.EditText",
      "android.widget.AutoCompleteTextView",
      "android.widget.MultiAutoCompleteTextView",
      "android.widget.SearchView",
      "androidx.appcompat.widget.SearchView",
      "androidx.appcompat.widget.AppCompatEditText"
    )

    /** Apps allowed to use the full accessible screen/page text path. */
    private val FULL_SCREEN_SCAN_PACKAGES = setOf(
      "com.google.android.googlequicksearchbox",
      "com.android.chrome"
    )

    private const val DETAIL_SCREEN_TEXT = "screen text"
    private const val DETAIL_PAGE_TEXT = "page text"
    private const val BLOCKED_CONTENT_LABEL = "blocked content"

    private val BROWSER_PACKAGES = setOf(
      "com.android.chrome",
      "com.chrome.beta",
      "com.chrome.dev",
      "com.chrome.canary",
      "org.chromium.chrome",
      "com.android.browser",
      "org.mozilla.firefox",
      "org.mozilla.firefox_beta",
      "org.mozilla.focus",
      "com.microsoft.emmx",
      "com.brave.browser",
      "com.sec.android.app.sbrowser",
      "com.opera.browser",
      "com.opera.mini.native",
      "com.duckduckgo.mobile.android",
      "com.ecosia.android",
      "com.vivaldi.browser",
      "com.kiwibrowser.browser",
      "com.yandex.browser"
    )

    @Volatile
    var isRunning: Boolean = false
      private set

    /**
     * True while the foreground-service notification is actually up. Set the
     * moment startForeground() succeeds and cleared on teardown, so the JS
     * health check can tell "service bound" from "foreground state also held".
     */
    @Volatile
    var isForegroundActive: Boolean = false
      private set

    @Volatile
    private var runningService: FocusAccessibilityService? = null

    /** Called from the JS module after the user edits the keyword/domain lists. */
    fun reload() {
      runningService?.refreshConfig()
    }
  }

  /** One matched rule: what matched (reason), the value that triggered it and the on-screen text. */
  private class Hit(val reason: String, val detail: String, val text: String)

  private val handler = Handler(Looper.getMainLooper())
  private var keywords: List<String> = emptyList()
  private var domains: List<String> = emptyList()
  private var excludedPackages: Set<String> = emptySet()

  /**
   * v1.2.0: one compiled pattern per keyword (both ZWNJ spellings), built in
   * [refreshConfig] so no regular expression is compiled on an accessibility
   * event — that callback must stay in the sub-millisecond range.
   */
  private var keywordPatterns: List<Regex> = emptyList()

  /**
   * v1.4.9: when the Strict Adult Content Lock is on, the built-in
   * [AdultFilter] list is compiled here as well. Keeping it in its own list
   * means the user's own keywords are never rewritten, and a hit can still be
   * reported as "adult" in the debug log.
   */
  private var adultPatterns: List<Regex> = emptyList()
  private var adultLock = false
  /** Only log the adult lock once per OFF→ON transition, not on every reload. */
  private var adultLockLogged = false

  private var enabled = true
  private var lastBlockAt = 0L
  private var lastScanAt = 0L
  private var lastScanPackage: String? = null
  private var lastFullScanWindowKey: String? = null

  /** Strict-lock guard throttle: one tree scan per STRICT_SCAN_MS at most. */
  private var lastStrictScanAt = 0L

  /**
   * v1.3.2: the activity class of the last Settings window (from
   * TYPE_WINDOW_STATE_CHANGED). `Settings$DeviceAdminSettingsActivity` lets the
   * guard fire on the first event of the page, before any tree walk.
   */
  private var lastSettingsActivity: String? = null
  private var lastAdminBackAt = 0L
  private var adminBackCount = 0
  // No throttle: while Protection is ON, always kick out of Tavakkol accessibility settings.

  override fun onServiceConnected() {
    super.onServiceConnected()
    runningService = this
    isRunning = true
    // v1.4.6: catch an update whose MY_PACKAGE_REPLACED was missed — Protection
    // must be OFF after any version change, before we read `enabled` below.
    FocusGuardStore.maybeResetOnUpdate(this)
    refreshConfig()
    FocusGuardStore.logEvent(
      this, "service_connected",
      text = "guard bound by the system: ${keywords.size} keyword(s), ${domains.size} domain(s)"
    )
    // v1.1.4: arm every resurrection path the moment the guard is up — the
    // alarm, the persisted job and the sticky watchdog. If this process gets
    // killed later, one of them brings it back.
    GuardScheduler.scheduleAll(this)
    GuardWatchdogService.start(this, "accessibility_connected")
    handler.postDelayed({ ensureForeground() }, WATCHDOG_ATTACH_DELAY_MS)
    Log.i(TAG, "service connected: ${keywords.size} keyword(s), ${domains.size} domain(s)")
  }

  override fun onUnbind(intent: Intent?): Boolean {
    // The system (or the user) unbound us — this is what happens when the
    // accessibility toggle is switched OFF. Recorded because "stopped
    // working" may mean exactly this happened overnight.
    FocusGuardStore.logEvent(
      this, "service_unbound",
      text = "system/user unbound the service (accessibility toggle turned off?)"
    )
    stopInternal()
    return super.onUnbind(intent)
  }

  override fun onDestroy() {
    FocusGuardStore.logEvent(
      this, "service_destroyed",
      text = "service object destroyed (process about to die or toggle off)"
    )
    stopInternal()
    super.onDestroy()
  }

  override fun onInterrupt() {
    // Nothing to interrupt: every event is handled synchronously. Logged
    // anyway because it is rare and interesting when it does happen.
    FocusGuardStore.logEvent(this, "service_interrupted", text = "system requested interrupt")
  }

  private fun stopInternal() {
    isRunning = false
    isForegroundActive = false
    runningService = null
    handler.removeCallbacksAndMessages(null)
    try {
      stopForeground(Service.STOP_FOREGROUND_REMOVE)
    } catch (error: Throwable) {
      // The service was not in the foreground — ignore.
    }
  }

  private fun refreshConfig() {
    keywords = FocusGuardStore.keywords(this)
    adultLock = FocusGuardStore.adultLock(this)
    // The built-in adult domains join the user's list for matching, but the
    // stored list is never touched — switching the lock off restores exactly
    // what the user typed.
    val userDomains = FocusGuardStore.domains(this)
    domains = if (adultLock) (userDomains + AdultFilter.DOMAINS).distinct() else userDomains
    excludedPackages = FocusGuardStore.excludedApps(this).toSet()
    enabled = FocusGuardStore.isEnabled(this)
    keywordPatterns = compileKeywordPatterns(keywords)
    adultPatterns = if (adultLock) compileKeywordPatterns(AdultFilter.KEYWORDS) else emptyList()
    if (adultLock && !adultLockLogged) {
      adultLockLogged = true
      FocusGuardStore.logEvent(
        this, "adult_lock_on",
        text = "strict adult lock active: ${adultPatterns.size} pattern(s) + " +
          "${AdultFilter.DOMAINS.size} built-in domain(s)"
      )
    } else if (!adultLock) {
      adultLockLogged = false
    }
  }

  /**
   * v1.2.0 whole-word matcher.
   *
   * Until v1.1.4 a keyword was matched with `text.contains(keyword)`, so a short
   * word matched inside a longer one — the owner's example: "گی" firing inside
   * "پیام‌رسان". Now every keyword becomes a pattern with word boundaries on
   * both sides, so only a whole word (or an exact multi-word phrase) matches.
   *
   * Persian needs two extra steps before the boundary check is meaningful:
   *  - the Arabic forms of yeh/kaf/heh (ي ك ة) and the Persian ones (ی ک ه) must
   *    compare equal, because two keyboards type the same word differently;
   *  - ZWNJ (نیم‌فاصله) is invisible: "پیام‌رسان" and "پیامرسان" are the same
   *    word for the user. Both are matched (one variant keeps the ZWNJ as a
   *    space, one glues the parts together) so a phrase typed either way hits.
   */
  private fun compileKeywordPatterns(list: List<String>): List<Regex> {
    if (list.isEmpty()) return emptyList()
    val patterns = LinkedHashSet<Regex>()
    for (keyword in list) {
      // Text and keyword are normalized the same way, in both ZWNJ spellings.
      for (zwnjAsSpace in booleanArrayOf(false, true)) {
        val normalized = normalizeForMatch(keyword, zwnjAsSpace)
        if (normalized.isEmpty()) continue
        buildWordPattern(normalized)?.let { patterns.add(it) }
      }
    }
    return patterns.toList()
  }

  /** "سایت شرط بندی" → (?<![\p{L}\p{N}])سایت\s+شرط\s+بندی(?![\p{L}\p{N}]) */
  private fun buildWordPattern(normalizedPhrase: String): Regex? {
    val words = normalizedPhrase.split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return null
    val body = words.joinToString("\\s+") { java.util.regex.Pattern.quote(it) }
    return try {
      Regex("(?<!$WORD_CHAR)$body(?!$WORD_CHAR)")
    } catch (error: Throwable) {
      // A keyword that cannot be expressed as a pattern must never crash the
      // guard — it is simply skipped (and the log says so at connect time).
      Log.w(TAG, "keyword pattern failed: ${error.message}")
      null
    }
  }

  /**
   * Folds the spelling differences that make two identical words look different:
   * Arabic yeh/kaf/heh → Persian, diacritics + tatweel dropped, ZWNJ optionally
   * turned into a space, lower-cased for Latin keywords, whitespace collapsed.
   */
  private fun normalizeForMatch(raw: String, zwnjAsSpace: Boolean): String {
    val out = StringBuilder(raw.length)
    for (ch in raw) {
      when {
        ch == ZWNJ || ch == ZWJ -> if (zwnjAsSpace) out.append(' ')
        // Directional marks and Arabic diacritics/tatweel are invisible.
        ch == '\u200E' || ch == '\u200F' || ch == '\u061C' -> Unit
        ch.code in 0x064B..0x065F || ch.code == 0x0670 || ch.code == 0x0640 -> Unit
        ch == 'ي' || ch == 'ى' -> out.append('ی')
        ch == 'ك' -> out.append('ک')
        ch == 'ة' || ch == 'ۀ' -> out.append('ه')
        ch.isWhitespace() -> out.append(' ')
        else -> out.append(ch.lowercaseChar())
      }
    }
    return out.toString().replace(WHITESPACE, " ").trim()
  }

  /**
   * v1.1.4: makes sure SOME foreground service holds this process. The watchdog
   * is preferred because it is the one Android restarts by itself; this service
   * is only a fallback for OEM builds that refuse a background
   * startForegroundService. Either way the process is never left as a plain
   * killable background process — which is what silently stopped the guard.
   */
  private fun ensureForeground() {
    if (GuardWatchdogService.isForeground) return
    if (isForegroundActive) return
    FocusGuardStore.logEvent(
      this, "fgs_fallback",
      text = "watchdog not foreground — accessibility service holds it instead"
    )
    startForegroundGuard()
  }

  /**
   * v1.1.2 fallback path: promotes the bound accessibility service into the
   * foreground state with its own notification. Kept for OEMs where the
   * watchdog cannot start from the background. If this call fails too the guard
   * keeps working, it just loses the notification.
   */
  private fun startForegroundGuard() {
    try {
      val manager = getSystemService(NotificationManager::class.java)
      if (Build.VERSION.SDK_INT >= 26) {
        val channel = NotificationChannel(
          NOTIFICATION_CHANNEL,
          FocusGuardStore.text(this, "Guard status", "وضعیت محافظ"),
          NotificationManager.IMPORTANCE_LOW
        )
        channel.description = FocusGuardStore.text(
          this,
          "Shown while the Tavakkol guard is running.",
          "تا زمانی که محافظ توکل روشن است نمایش داده می‌شود."
        )
        channel.setShowBadge(false)
        manager?.createNotificationChannel(channel)
      }
      val launchIntent = packageManager?.getLaunchIntentForPackage(packageName)
      val contentIntent = launchIntent?.let {
        PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
      }
      val builder = if (Build.VERSION.SDK_INT >= 26) {
        Notification.Builder(this, NOTIFICATION_CHANNEL)
      } else {
        @Suppress("DEPRECATION") Notification.Builder(this)
      }
      val notification = builder
        .setContentTitle(
          FocusGuardStore.text(this, "Tavakkol is active", "توکل فعال است")
        )
        .setContentText(
          FocusGuardStore.text(
            this,
            "Keyword and domain guard is watching this screen.",
            "محافظ کلمه‌ها و سایت‌ها این صفحه را زیر نظر دارد."
          )
        )
        .setSmallIcon(android.R.drawable.ic_lock_lock)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(contentIntent)
        .build()
      if (Build.VERSION.SDK_INT >= 34) {
        startForeground(
          NOTIFICATION_ID,
          notification,
          ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
      } else {
        startForeground(NOTIFICATION_ID, notification)
      }
      isForegroundActive = true
      FocusGuardStore.logEvent(
        this, "fgs_started",
        text = "foreground state + persistent notification active (accessibility fallback)"
      )
      Log.i(TAG, "foreground guard started")
    } catch (error: Throwable) {
      // If startForeground() is refused (e.g. ForegroundServiceStartNotAllowedException)
      // the guard keeps working but the process stays killable background —
      // which is the exact scenario the debug log now has to reveal.
      FocusGuardStore.logEvent(
        this, "fgs_failed",
        text = "startForeground() refused: ${error.javaClass.simpleName}: ${error.message}"
      )
      Log.w(TAG, "foreground guard failed: ${error.message}")
    }
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent) {
    // v1.3.2: remember which Settings screen opened. The class name of a
    // WINDOW_STATE_CHANGED event is the only place Android exposes the activity
    // of another app, and it is what makes the Device-admin guard instant.
    rememberSettingsActivity(event)

    // v1.4.26: when Protection is ON, the Xiaomi/HyperOS "Background autostart"
    // page is a bypass route (allow Tavakkol to start itself and the guard
    // survives a kill). Eject immediately; this is independent of the Device
    // Admin guard and must run before the general enabled/keyword gate.
    if (guardBackgroundAutostart(event)) return

    // v1.4.26: when Protection is ON, block the Android Accessibility Service
    // settings page for Tavakkol guard so the service cannot be toggled off.
    if (guardAccessibilityServiceSettings(event)) return

    // v1.3.1/v1.3.2 strict lock: runs even with an empty keyword list, and
    // before the enabled check, because it protects the APP ITSELF, not the
    // browsing.
    if (guardStrictSettings(event)) return

    if (!enabled || (keywordPatterns.isEmpty() && domains.isEmpty())) return

    val eventPackage = event.packageName?.toString() ?: return
    // Rule 1: ignore our own app completely — the keyword/domain TextInputs on
    // the setup screen contain the block lists, so inspecting them would block
    // FocusBlocker exactly while the user edits the lists.
    if (isOwnPackage(eventPackage)) return
    // Rule 2 (v1.2.0): apps the user excluded in Settings are never inspected —
    // no keyword hit, no tree walk, no block. The exclusion list lives in
    // SharedPreferences, so it holds while React Native is dead.
    if (isExcludedPackage(eventPackage)) return
    if (!isRelevantEvent(event.eventType)) return

    val now = System.currentTimeMillis()
    if (now - lastBlockAt < BLOCK_COOLDOWN_MS) return

    // 1. Fastest targeted path: the node that just changed. Since v1.1.2 a
    //    TYPE_VIEW_TEXT_CHANGED is matched in ANY view — that is what catches
    //    the Google search widget, the Chrome omnibox and Telegram/Rubika
    //    message bubbles. Every other event type keeps the v1.1.1 behavior and
    //    matches only input fields.
    if (keywordPatterns.isNotEmpty()) {
      val isTextChange = event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
      val source = safeSource(event)
      if (source != null) {
        try {
          val sourceText = source.text?.toString()
          if (!isOwnPackage(source.packageName?.toString()) && matchesKeyword(sourceText)) {
            val isField = isTextField(source)
            if (isField || isTextChange) {
              // The IME (Gboard suggestions) fires text events while OUR setup
              // screen is the active window — never block inside our own app.
              if (!ownWindowActive()) {
                val adultHit = matchesAdultKeyword(sourceText)
                FocusGuardStore.logEvent(
                  this, if (adultHit) "adult_detected" else "keyword_detected", eventPackage,
                  "“${sourceText ?: ""}” via ${if (isField) "input field" else "text change"}" +
                    if (adultHit) " (adult lock list)" else ""
                )
                triggerBlock(
                  eventPackage,
                  if (adultHit) REASON_ADULT else REASON_KEYWORD,
                  if (isField) "input field" else "text change"
                )
                return
              }
            }
          }
        } finally {
          recycleQuietly(source)
        }
      } else if (isTextChange && matchesKeyword(eventText(event))) {
        // No source node on this event: the event still carries the changed text.
        if (!ownWindowActive()) {
          val adultHit = matchesAdultKeyword(eventText(event))
          FocusGuardStore.logEvent(
            this, if (adultHit) "adult_detected" else "keyword_detected", eventPackage,
            "“${eventText(event) ?: ""}” via event text" + if (adultHit) " (adult lock list)" else ""
          )
          triggerBlock(eventPackage, if (adultHit) REASON_ADULT else REASON_KEYWORD, "text change")
          return
        }
      }
    }

    // The window that is actually on screen decides what is inspected. Events
    // from the keyboard, the launcher or System UI can arrive while OUR window
    // is the active one — checking the root package is what makes "ignore our
    // own app" airtight.
    val root = activeRoot() ?: return
    val windowPackage = try {
      root.packageName?.toString()
    } catch (error: Throwable) {
      null
    } ?: eventPackage
    if (isOwnPackage(windowPackage)) {
      recycleQuietly(root)
      return
    }
    if (isExcludedPackage(windowPackage)) {
      recycleQuietly(root)
      return
    }

    // 2. Tree walk for everything the event does not carry: input fields that did
    //    not emit the event, and the browser address bar. Throttled per app.
    val windowKey = "$windowPackage|${event.className?.toString() ?: ""}|${event.windowId}"
    val windowChanged = windowKey != lastScanPackage
    val editEvent = isEditEvent(event.eventType)
    val contentChanged = event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
    val scanSignal = editEvent || contentChanged
    val gatedFullScan = shouldFullScanBrowser(windowPackage, windowKey, windowChanged, scanSignal)
    val trustedForegroundBrowser = windowPackage?.let { FULL_SCREEN_SCAN_PACKAGES.contains(it) } == true
    if (!trustedForegroundBrowser && !windowChanged && !scanSignal && !gatedFullScan && now - lastScanAt < SCAN_INTERVAL_MS) {
      recycleQuietly(root)
      return
    }
    // Resource optimization: deep full-screen scan only while trusted browser is in foreground.
    // When user leaves browser (Telegram/Instagram/etc.), this path is not taken and
    // the normal lightweight/input-field-only scan applies.
    if (trustedForegroundBrowser && !windowChanged && !editEvent && now - lastScanAt < SCAN_INTERVAL_MS) {
      recycleQuietly(root)
      return
    }
    lastScanPackage = windowKey
    lastScanAt = now

    try {
      val hit = inspectWindows(root, windowPackage, event, gatedFullScan)
      if (hit != null) {
        if (hit.reason == REASON_KEYWORD) {
          FocusGuardStore.logEvent(
            this, "keyword_detected", windowPackage, "“${hit.text}” via ${hit.detail}"
          )
        } else if (hit.reason == REASON_ADULT) {
          FocusGuardStore.logEvent(
            this, "adult_detected", windowPackage,
            "“${hit.text}” via ${hit.detail} (adult lock list)"
          )
        } else {
          FocusGuardStore.logEvent(
            this, "domain_detected", windowPackage, "blocked host: ${hit.detail}"
          )
        }
        triggerBlock(windowPackage, hit.reason, hit.detail)
      }
    } catch (error: Throwable) {
      FocusGuardStore.logEvent(
        this, "scan_failed", windowPackage,
        "tree scan failed: ${error.javaClass.simpleName}: ${error.message}"
      )
      Log.w(TAG, "scan failed: ${error.message}")
    } finally {
      recycleQuietly(root)
    }
  }

  /**
   * True when [candidate] is this application (the setup screen). Both the
   * runtime package name and the build-time application id are compared, plus
   * the accessibility component's own package, so no variant slips through.
   */
  private fun isOwnPackage(candidate: String?): Boolean {
    if (candidate.isNullOrEmpty()) return false
    if (candidate == APP_PACKAGE_NAME) return true
    if (candidate == packageName) return true
    return candidate == "com.focusblocker.guard"
  }

  /** True when the user added this package to the Excluded Apps list (v1.2.0). */
  private fun isExcludedPackage(candidate: String?): Boolean {
    if (candidate.isNullOrEmpty()) return false
    return excludedPackages.contains(candidate)
  }

  private fun isRelevantEvent(eventType: Int): Boolean = when (eventType) {
    AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
    AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
    AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
    AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED,
    AccessibilityEvent.TYPE_VIEW_SCROLLED,
    AccessibilityEvent.TYPE_VIEW_FOCUSED -> true
    else -> false
  }

  private fun isEditEvent(eventType: Int): Boolean = when (eventType) {
    AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
    AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED,
    AccessibilityEvent.TYPE_VIEW_FOCUSED -> true
    else -> false
  }

  private data class NodeSignals(
    val hasUrlHint: Boolean,
    val hasBrowserAffordance: Boolean,
    val hasWebView: Boolean,
    val hasEditable: Boolean,
    val hasSingleLineUrlEditable: Boolean,
    val hasTopWideSingleLineUrlEditable: Boolean,
  )

  private fun classNameOf(node: AccessibilityNodeInfo): String =
    node.className?.toString()?.lowercase(Locale.ROOT) ?: ""

  private fun idOf(node: AccessibilityNodeInfo): String =
    node.viewIdResourceName?.lowercase(Locale.ROOT) ?: ""

  private fun textOf(node: AccessibilityNodeInfo): String =
    node.text?.toString().orEmpty()

  private fun isWebViewNode(node: AccessibilityNodeInfo): Boolean {
    val c = classNameOf(node)
    return c.contains("webview")
  }

  private fun isKnownBrowserPackage(packageName: String): Boolean = BROWSER_PACKAGES.contains(packageName)

  private fun hasBrowserAffordanceSignal(node: AccessibilityNodeInfo): Boolean {
    val id = idOf(node)
    val desc = node.contentDescription?.toString()?.lowercase(Locale.ROOT).orEmpty()
    val hay = "$id $desc"
    return hay.contains("reload") || hay.contains("refresh") || hay.contains("home") ||
      hay.contains("forward") || hay.contains("back") || hay.contains("tab") ||
      hay.contains("omnibox") || hay.contains("address") || hay.contains("url") ||
      hay.contains("search")
  }

  private fun isTopWideSingleLineEditable(node: AccessibilityNodeInfo, root: AccessibilityNodeInfo): Boolean {
    val fieldLike = node.isEditable || node.isFocusable || isTextField(node)
    if (!fieldLike) return false
    if (!isSingleLineLike(node)) return false
    val rect = android.graphics.Rect()
    try {
      node.getBoundsInScreen(rect)
      val rootRect = android.graphics.Rect()
      root.getBoundsInScreen(rootRect)
      val width = rect.width()
      val rootWidth = rootRect.width().coerceAtLeast(1)
      val top = rect.top
      val rootTop = rootRect.top
      val nearTop = top <= rootTop + (rootRect.height() * 0.35).toInt() + 200
      val wide = width >= (rootWidth * 0.45).toInt()
      return nearTop && wide
    } catch (_: Throwable) {
      return false
    }
  }

  private fun nodeSignals(node: AccessibilityNodeInfo, root: AccessibilityNodeInfo): NodeSignals {
    val hasUrlHint = isUrlBar(idOf(node))
    val c = classNameOf(node)
    val editable = node.isEditable || c.contains("edittext") || c.contains("textfield") || c.contains("autocompletetextview")
    val urlLike = looksLikeUrl(node.text) || looksLikeUrl(node.hintText)
    val singleLine = isSingleLineLike(node)
    val singleLineUrlEditable = editable && singleLine && (hasUrlHint || urlLike)
    return NodeSignals(
      hasUrlHint = hasUrlHint,
      hasBrowserAffordance = hasBrowserAffordanceSignal(node),
      hasWebView = isWebViewNode(node),
      hasEditable = editable,
      hasSingleLineUrlEditable = singleLineUrlEditable,
      hasTopWideSingleLineUrlEditable = isTopWideSingleLineEditable(node, root) && (hasUrlHint || urlLike || singleLineUrlEditable),
    )
  }

  private data class BrowserAssessment(
    val score: Int,
    val isCandidate: Boolean,
    val hasConcreteUrlBar: Boolean,
    val hasWebView: Boolean,
    val ambiguous: Boolean,
  )

  private fun assessBrowserCandidate(signals: List<NodeSignals>, packageName: String): BrowserAssessment {
    var hasUrlHint = false
    var hasTopWide = false
    var hasWebView = false
    var hasAffordance = false
    for (s in signals) {
      hasUrlHint = hasUrlHint || s.hasUrlHint
      hasTopWide = hasTopWide || s.hasTopWideSingleLineUrlEditable
      hasWebView = hasWebView || s.hasWebView
      hasAffordance = hasAffordance || s.hasBrowserAffordance
    }
    var score = 0
    if (hasUrlHint || hasTopWide) score += 3
    if (hasWebView) score += 2
    if (hasAffordance) score += 1
    if (isKnownBrowserPackage(packageName)) score += 1
    val isCandidate = score >= 3
    val ambiguous = score in 1..2
    return BrowserAssessment(
      score = score,
      isCandidate = isCandidate,
      hasConcreteUrlBar = hasUrlHint || hasTopWide,
      hasWebView = hasWebView,
      ambiguous = ambiguous,
    )
  }

  private fun shouldFullScanBrowser(
    packageName: String,
    windowKey: String,
    windowChanged: Boolean,
    scanSignal: Boolean,
  ): Boolean {
    // v1.4.27 restore: trusted Chrome/Google widget always gets full visible-screen scan
    // while in foreground, regardless of candidate/window-key gating.
    if (FULL_SCREEN_SCAN_PACKAGES.contains(packageName)) return true
    // Unknown/other browsers keep conservative gating to save resources.
    if (!windowChanged && !scanSignal) return false
    if (isKnownBrowserPackage(packageName)) return true
    if (windowChanged) return true
    return lastFullScanWindowKey == windowKey
  }

  private data class TreeScan(
    val hit: Hit? = null,
    val signals: List<NodeSignals> = emptyList(),
    val hasConcreteUrlBar: Boolean = false,
    val hasWebView: Boolean = false,
  )

  private fun inspectWindows(
    activeRoot: AccessibilityNodeInfo,
    packageName: String,
    event: AccessibilityEvent,
    gatedFullScan: Boolean,
  ): Hit? {
    if (isExcludedPackage(packageName)) return null

    val roots = ArrayList<Pair<AccessibilityNodeInfo, Boolean>>() // root, isActive
    roots.add(activeRoot to true)
    try {
      val wins = windows
      if (wins != null) {
        for (w in wins) {
          if (roots.size >= MAX_WINDOWS) break
          val wr = try { w.root } catch (_: Throwable) { null } ?: continue
          val wp = try { wr.packageName?.toString() } catch (_: Throwable) { null }
          if (wp != packageName) { recycleQuietly(wr); continue }
          if (wr == activeRoot) { recycleQuietly(wr); continue }
          roots.add(wr to false)
        }
      }
    } catch (_: Throwable) {
      // windows not available; fall back to active root only
    }

    // Pass 1: classify using active window (bounded) so we know if full scan is allowed.
    val activeSignals = ArrayList<NodeSignals>()
    val activeProbe = inspectTree(roots[0].first, packageName, collectFullScreen = false, maxNodes = 140, maxDepth = PROBE_MAX_DEPTH, signalsOut = activeSignals)
    if (activeProbe.hit != null) {
      recycleExtraRoots(roots)
      return activeProbe.hit
    }
    val activeAssessmentRaw = assessBrowserCandidate(activeSignals, packageName)
    val activeAssessment = if (isKnownBrowserPackage(packageName) && !activeAssessmentRaw.isCandidate) {
      activeAssessmentRaw.copy(isCandidate = true, score = maxOf(activeAssessmentRaw.score, 3))
    } else activeAssessmentRaw

    // For non-browser non-candidate packages, keep the old cheap behavior:
    // input/keyword only; do not do expensive full-screen/page scans.
    if (!activeAssessment.isCandidate && !activeAssessment.ambiguous && !isKnownBrowserPackage(packageName)) {
      // still check other windows only for URL bars / inputs (small) if any
      var total = 140
      for (i in 1 until roots.size) {
        if (total >= MAX_WINDOW_TOTAL_NODES) break
        val r = inspectTree(roots[i].first, packageName, collectFullScreen = false, maxNodes = minOf(WINDOW_MAX_NODES, MAX_WINDOW_TOTAL_NODES - total), maxDepth = 10, signalsOut = null)
        total += WINDOW_MAX_NODES
        if (r.hit != null) { recycleExtraRoots(roots); return r.hit }
      }
      recycleExtraRoots(roots)
      return null
    }

    // Determine if full scan should run.
    // - Trusted FULL_SCREEN_SCAN_PACKAGES (Chrome, Google app): restore v1.4.27 behavior —
    //   always full-scan visible screen text (keywords/adult) and allow domain match from
    //   visible text like before. This is the proven path for Google results pages.
    // - Candidate browsers (known or detected): full page text scan for keywords/adult + domain only via concrete URL bar.
    // - Ambiguous WebView/browser-like packages (score 1-2, e.g. custom WebView browser with no URL bar hint):
    //   allow full-screen keyword/adult scan (partial) but NEVER domain extraction without a concrete URL bar.
    val trustedFullScreen = FULL_SCREEN_SCAN_PACKAGES.contains(packageName)
    val allowFullScan = activeAssessment.isCandidate && gatedFullScan
    val allowTrustedLegacyScan = trustedFullScreen
    val allowPartialWebViewScan = !allowFullScan && !allowTrustedLegacyScan && gatedFullScan && activeAssessment.ambiguous && activeAssessment.hasWebView
    if (allowFullScan || allowTrustedLegacyScan || allowPartialWebViewScan) lastFullScanWindowKey = "$packageName|${event.className?.toString() ?: ""}|${event.windowId}"

    // Pass 2: full scan active window when allowed (re-scan with screen collection).
    if (allowTrustedLegacyScan) {
      // v1.4.27 path: Chrome/Google app get full visible-screen scan at legacy depth.
      val full = inspectTree(roots[0].first, packageName, collectFullScreen = true, maxNodes = CANDIDATE_MAX_NODES, maxDepth = MAX_DEPTH, signalsOut = null, knownAssessment = activeAssessment)
      if (full.hit != null) { recycleExtraRoots(roots); return full.hit }
    } else if (allowFullScan || allowPartialWebViewScan) {
      // v1.4.34: WebView candidates scan to FULL_SCAN_MAX_DEPTH_WEBVIEW (results
      // pages hide blocked text at depth 24-29); others keep the cheap 18-cap.
      val fullScanDepth =
        if (activeAssessment.hasWebView) FULL_SCAN_MAX_DEPTH_WEBVIEW else FULL_SCAN_MAX_DEPTH
      val full = inspectTree(roots[0].first, packageName, collectFullScreen = true, maxNodes = CANDIDATE_MAX_NODES, maxDepth = fullScanDepth, signalsOut = null, knownAssessment = activeAssessment)
      if (full.hit != null) { recycleExtraRoots(roots); return full.hit }
    } else if (activeAssessment.ambiguous) {
      // Ambiguous non-WebView: input keyword checks already done by probe; only allow domain when concrete URL bar exists.
      if (activeAssessment.hasConcreteUrlBar && domains.isNotEmpty()) {
        val urlOnly = inspectTree(roots[0].first, packageName, collectFullScreen = false, maxNodes = 140, maxDepth = 10, signalsOut = null, domainOnly = true, knownAssessment = activeAssessment)
        if (urlOnly.hit != null) { recycleExtraRoots(roots); return urlOnly.hit }
      }
    }

    // Other windows (bounded): only inspect when active is candidate/ambiguous or to find URL bar.
    var total = if (allowFullScan) CANDIDATE_MAX_NODES else 140
    for (i in 1 until roots.size) {
      if (total >= MAX_WINDOW_TOTAL_NODES) break
      val budget = minOf(WINDOW_MAX_NODES, MAX_WINDOW_TOTAL_NODES - total)
      val r = inspectTree(roots[i].first, packageName, collectFullScreen = false, maxNodes = budget, maxDepth = 10, signalsOut = null, knownAssessment = activeAssessment)
      total += budget
      if (r.hit != null) { recycleExtraRoots(roots); return r.hit }
    }

    recycleExtraRoots(roots)
    return null
  }

  private fun recycleExtraRoots(roots: List<Pair<AccessibilityNodeInfo, Boolean>>) {
    // activeRoot (index 0, isActive true) is recycled by caller's finally.
    for (i in 1 until roots.size) {
      recycleQuietly(roots[i].first)
    }
  }

  /**
   * Walks a window tree once. Input fields and address bars are collected for
   * every app; browser candidates may additionally expose visible screen text
   * to the same local rules (only when collectFullScreen=true). No text is stored or logged.
   */
  private fun inspectTree(
    root: AccessibilityNodeInfo,
    packageName: String,
    collectFullScreen: Boolean = false,
    maxNodes: Int = MAX_NODES,
    maxDepth: Int = MAX_DEPTH,
    signalsOut: MutableList<NodeSignals>? = null,
    domainOnly: Boolean = false,
    knownAssessment: BrowserAssessment? = null,
  ): TreeScan {
    // An excluded app is invisible to the guard, whatever the tree says.
    if (isExcludedPackage(packageName)) return TreeScan()
    val urlTexts = ArrayList<String>()
    val inputTexts = ArrayList<CharSequence>()
    var hasUrlBar = false
    var hasWebView = false
    val screenDetail =
      if (packageName == "com.google.android.googlequicksearchbox") DETAIL_SCREEN_TEXT else DETAIL_PAGE_TEXT
    val fullScreenTexts = ArrayList<CharSequence>()

    val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
    queue.addLast(root to 0)
    var visited = 0

    while (queue.isNotEmpty() && visited < maxNodes) {
      val entry = queue.removeFirst()
      val node = entry.first
      val depth = entry.second
      visited += 1

      val sig = nodeSignals(node, root)
      signalsOut?.add(sig)
      if (sig.hasWebView) hasWebView = true

      val viewId = node.viewIdResourceName ?: ""
      val nodeIsUrlBar = sig.hasUrlHint
      if (nodeIsUrlBar) {
        hasUrlBar = true
        node.text?.let {
          // An address bar is also an input field: a blocked keyword typed into
          // the omnibox must be caught by the keyword rule too.
          urlTexts.add(it.toString())
          if (!domainOnly) inputTexts.add(it)
        }
        node.contentDescription?.let { urlTexts.add(it.toString()) }
      } else if (isTextField(node)) {
        if (!domainOnly) {
          node.text?.let { inputTexts.add(it) }
          node.contentDescription?.let { inputTexts.add(it) }
        }
      }

      if (collectFullScreen) {
        node.text?.toString()?.let { text ->
          if (text.isNotBlank()) fullScreenTexts.add(text)
        }
        node.contentDescription?.toString()?.let { text ->
          if (text.isNotBlank()) fullScreenTexts.add(text)
        }
      }

      if (depth >= maxDepth) continue
      for (index in 0 until node.childCount) {
        val child = try {
          node.getChild(index)
        } catch (error: Throwable) {
          null
        } ?: continue
        queue.addLast(child to depth + 1)
      }
    }

    val assessment = knownAssessment ?: assessBrowserCandidate(signalsOut ?: emptyList(), packageName)
    val concreteUrlBar = hasUrlBar || assessment.hasConcreteUrlBar

    // Domains win over keywords: a blocked site is blocked whatever its text is.
    // Domain extraction priority: (1) URL bar text (2) only when concrete URL bar exists.
    // Never extract domain from arbitrary page content.
    if (domains.isNotEmpty() && concreteUrlBar) {
      val host = blockedHostIn(urlTexts)
      if (host != null) return TreeScan(Hit(REASON_DOMAIN, host, host), hasConcreteUrlBar = concreteUrlBar, hasWebView = hasWebView)
    }
    // v1.4.27 trusted packages (Chrome/Google app): also match domains visible in screen text.
    if (domains.isNotEmpty() && FULL_SCREEN_SCAN_PACKAGES.contains(packageName) && !concreteUrlBar) {
      val host = blockedHostIn(urlTexts + fullScreenTexts.map { it.toString() })
      if (host != null) return TreeScan(Hit(REASON_DOMAIN, host, host), hasConcreteUrlBar = concreteUrlBar, hasWebView = hasWebView)
    }
    // v1.4.34: candidate browsers (unknown WebView browsers) match blocked hosts
    // that are VISIBLE in page text — a results row showing "pornhub.com" must
    // kick out even though the page URL itself is the search engine. Still
    // host-pattern only (a host that exists on screen, never arbitrary words).
    if (domains.isNotEmpty() && collectFullScreen && assessment.isCandidate &&
      !FULL_SCREEN_SCAN_PACKAGES.contains(packageName)
    ) {
      val host = blockedHostIn(fullScreenTexts.map { it.toString() })
      if (host != null) return TreeScan(Hit(REASON_DOMAIN, host, host), hasConcreteUrlBar = concreteUrlBar, hasWebView = hasWebView)
    }

    if (!domainOnly && (keywordPatterns.isNotEmpty() || (collectFullScreen && adultPatterns.isNotEmpty()))) {
      if (keywordPatterns.isNotEmpty()) {
        for (text in inputTexts) {
          if (matchesKeyword(text)) {
            val reason = if (matchesAdultKeyword(text)) REASON_ADULT else REASON_KEYWORD
            return TreeScan(Hit(reason, "input field", text.toString()), hasConcreteUrlBar = concreteUrlBar, hasWebView = hasWebView)
          }
        }
      }
      if (collectFullScreen) {
        for (text in fullScreenTexts) {
          if (matchesKeyword(text)) {
            val reason = if (matchesAdultKeyword(text)) REASON_ADULT else REASON_KEYWORD
            return TreeScan(Hit(reason, screenDetail, BLOCKED_CONTENT_LABEL), hasConcreteUrlBar = concreteUrlBar, hasWebView = hasWebView)
          }
        }
      }
    }

    return TreeScan(null, signalsOut ?: emptyList(), concreteUrlBar, hasWebView)
  }

  private fun isUrlBar(viewId: String): Boolean {
    if (viewId.isEmpty()) return false
    val lower = viewId.lowercase()
    return URL_BAR_HINTS.any { lower.contains(it) }
  }

  /**
   * AccessibilityNodeInfo exposes no single-line flag (that is a TextView API),
   * so approximate it: no newline and a compact height on screen.
   */
  private fun isSingleLineLike(node: AccessibilityNodeInfo): Boolean {
    val text = node.text?.toString().orEmpty()
    if (text.contains('\n')) return false
    return try {
      val rect = android.graphics.Rect()
      node.getBoundsInScreen(rect)
      val maxHeight = (96 * resources.displayMetrics.density).toInt().coerceAtLeast(96)
      rect.height() in 1..maxHeight
    } catch (_: Throwable) {
      true
    }
  }

  /** True when the text itself looks like an address (scheme, www, or dotted host). */
  private fun looksLikeUrl(raw: CharSequence?): Boolean {
    val text = raw?.toString()?.trim().orEmpty()
    if (text.isEmpty() || text.any { it.isWhitespace() }) return false
    val lower = text.lowercase(Locale.ROOT)
    if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("www.")) return true
    return HOST_PATTERN.containsMatchIn(lower)
  }

  private fun isTextField(node: AccessibilityNodeInfo): Boolean {
    if (node.isEditable) return true
    val className = node.className?.toString() ?: return false
    return TEXT_FIELD_CLASSES.contains(className)
  }

  /** User keywords PLUS the built-in adult list (v1.4.9) when the lock is on. */
  private fun matchesKeyword(raw: CharSequence?): Boolean =
    matchesPatterns(raw, keywordPatterns) || matchesAdultKeyword(raw)

  /** True when the hit came from the built-in Strict Adult Content Lock list. */
  private fun matchesAdultKeyword(raw: CharSequence?): Boolean =
    adultPatterns.isNotEmpty() && matchesPatterns(raw, adultPatterns)

  private fun matchesPatterns(raw: CharSequence?, patterns: List<Regex>): Boolean {
    if (raw.isNullOrEmpty() || patterns.isEmpty()) return false
    val source = raw.toString()
    if (source.isEmpty()) return false
    // Both ZWNJ spellings of the same on-screen text, so a keyword typed with a
    // نیم‌فاصله still matches text that has none (and the other way round).
    val glued = normalizeForMatch(source, zwnjAsSpace = false)
    val spaced = normalizeForMatch(source, zwnjAsSpace = true)
    for (pattern in patterns) {
      if (pattern.containsMatchIn(glued) || pattern.containsMatchIn(spaced)) return true
    }
    return false
  }

  private fun blockedHostIn(values: List<String>): String? {
    for (raw in values) {
      // v1.4.34: check EVERY host in the text, not only the first — a page
      // text node can list several hosts before the blocked one.
      for (match in HOST_PATTERN.findAll(raw)) {
        val host = FocusGuardStore.normalizeDomain(match.groupValues[1])
        if (host.isEmpty()) continue
        for (domain in domains) {
          if (host == domain || host.endsWith(".$domain")) return host
        }
      }
    }
    return null
  }

  /**
   * The "keep the system pages away" guard (v1.3.1, tightened in v1.3.2).
   *
   * Fires while **Protection is ON** — the Partner PIN is only needed to open
   * the app, never to keep the Device-admin / app-info pages away. With
   * Protection off the guard is silent, so the owner can reach the page freely.
   *
   * Two detections, strongest first:
   *   1. the Settings ACTIVITY name (DeviceAdminSettings / DeviceAdminAdd) —
   *      available from the WINDOW_STATE_CHANGED event, no tree walk needed;
   *   2. the page text, as a fallback for builds that report no activity name.
   *
   * Back is pressed immediately; if the page survives, Back is pressed again and
   * after MAX_ADMIN_BACKS the guard goes Home instead, so the page cannot be
   * opened at all while Protection is on.
   */
  private fun guardStrictSettings(event: AccessibilityEvent): Boolean {
    val pkg = try {
      event.packageName?.toString()
    } catch (error: Throwable) {
      null
    } ?: return false
    if (pkg !in SETTINGS_PACKAGES) return false
    if (!FocusGuardStore.isEnabled(this)) return false

    val now = System.currentTimeMillis()
    val activity = lastSettingsActivity?.lowercase()
    val activityIsAdmin = activity != null && ADMIN_ACTIVITY_TOKENS.any { activity.contains(it) }

    if (activityIsAdmin) {
      FocusGuardStore.logEvent(this, "strict_guard", pkg, "device admin activity: $activity")
      Toast.makeText(this, guardLockedMessage(), Toast.LENGTH_SHORT).show()
      pressBackOutOfAdminPage(now)
      return true
    }

    if (now - lastStrictScanAt < STRICT_SCAN_MS) return false
    lastStrictScanAt = now

    val root = activeRoot() ?: return false
    try {
      val screen = collectScreenText(root).lowercase()
      if (screen.isEmpty()) return false

      val adminPage = ADMIN_PAGE_TOKENS.any { screen.contains(it) }
      val ourPage = OUR_PAGE_TOKENS.any { screen.contains(it) }
      val dangerous = DANGER_TOKENS.any { screen.contains(it) }
      if (!adminPage && !(ourPage && dangerous)) return false

      val detail = if (adminPage) "device admin page" else "app info page"
      FocusGuardStore.logEvent(this, "strict_guard", pkg, detail)
      Toast.makeText(this, guardLockedMessage(), Toast.LENGTH_SHORT).show()
      pressBackOutOfAdminPage(now)
      return true
    } catch (error: Throwable) {
      FocusGuardStore.logEvent(
        this, "scan_failed", pkg,
        "strict scan failed: ${error.javaClass.simpleName}: ${error.message}"
      )
      return false
    } finally {
      recycleQuietly(root)
    }
  }

  /**
   * v1.4.26: ejects the Xiaomi/HyperOS "Background autostart" page while Protection
   * is ON. Allowing Tavakkol there would let the guard start itself after a kill,
   * which defeats Protection. This is a dedicated settings-page hook, not a general
   * Back gate, and it never touches any other app.
   *
   * Detection is cheap and exact: the MIUI security-center package plus the
   * autostart activity class name (AutoStartManagementActivity /
   * AutoStartDetailManagementActivity), both of which arrive in the
   * WINDOW_STATE_CHANGED event — no tree walk is needed.
   */
  private fun guardBackgroundAutostart(event: AccessibilityEvent): Boolean {
    if (!FocusGuardStore.isEnabled(this)) return false
    if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return false

    val pkg = try {
      event.packageName?.toString()
    } catch (error: Throwable) {
      null
    } ?: return false
    if (pkg != "com.miui.securitycenter") return false

    val className = try {
      event.className?.toString()
    } catch (error: Throwable) {
      null
    }
    val activity = (className ?: lastSettingsActivity)?.lowercase() ?: return false
    if (!activity.contains("autostart")) return false

    FocusGuardStore.logEvent(this, "autostart_guard", pkg, "background autostart page: $activity")
    Toast.makeText(this, guardLockedMessage(), Toast.LENGTH_SHORT).show()
    performGlobalAction(GLOBAL_ACTION_BACK)
    return true
  }

  /**
   * While Protection is ON, close ONLY our own Accessibility Service
   * detail page (the screen that carries the disable switch), so the service
   * cannot be toggled off.
   *
   * Deliberately narrow — the Accessibility services LIST, other services'
   * detail pages and every other Accessibility screen stay open. The page is
   * identified by our service label PLUS a row that only a detail page shows
   * (the "Use <label>" switch, the "<label> shortcut" row or "App info"), and
   * the list header is an explicit veto. See [isOurServiceDetailPage].
   */
  private fun guardAccessibilityServiceSettings(event: AccessibilityEvent): Boolean {
    if (!FocusGuardStore.isEnabled(this)) return false

    val pkg = try {
      event.packageName?.toString()
    } catch (error: Throwable) {
      null
    } ?: return false
    if (pkg != "com.android.settings") return false

    val className = try {
      event.className?.toString()?.lowercase()
    } catch (error: Throwable) {
      null
    } ?: ""
    val activity = className.ifEmpty { lastSettingsActivity?.lowercase() ?: "" }
    // MIUI hosts our service detail page in com.android.settings/.SubSettings,
    // whose class name carries no "accessibility" token — accept that host and
    // let the content predicate below prove it is our own page.
    val onAccessibilityHost = activity.contains("accessibility") ||
      activity.endsWith(".subsettings")
    if (!onAccessibilityHost) return false

    val root = try {
      rootInActiveWindow
    } catch (error: Throwable) {
      null
    } ?: return false

    val isOurPage = try {
      isOurServiceDetailPage(collectScreenText(root))
    } catch (error: Throwable) {
      false
    } finally {
      recycleQuietly(root)
    }
    if (!isOurPage) return false

    FocusGuardStore.logEvent(this, "accessibility_guard", pkg, "blocked our service page: $activity")
    Toast.makeText(this, guardLockedMessage(), Toast.LENGTH_SHORT).show()
    performGlobalAction(GLOBAL_ACTION_BACK)
    return true
  }

  /**
   * True only for OUR service's detail page. Requires our label
   * (English or Persian as shipped) AND one detail-only row, and vetoes the
   * services list. Pure text in, boolean out — the regression test feeds this
   * with real AOSP strings so a future edit cannot silently widen the guard.
   */
  internal fun isOurServiceDetailPage(screenText: String): Boolean {
    val text = normalizeForMatch(screenText, true)
    if (text.isEmpty()) return false

    val label = OUR_SERVICE_LABELS
      .map { normalizeForMatch(it, true) }
      .firstOrNull { text.contains(it) }
      ?: return false

    if (LIST_PAGE_TOKENS.any { text.contains(normalizeForMatch(it, true)) }) return false

    return text.contains("use $label") ||
      text.contains("استفاده از $label") ||
      text.contains("$label shortcut") ||
      text.contains("میان بر $label") ||
      text.contains("app info") ||
      text.contains("اطلاعات برنامه")
  }

  /**
   * v1.3.2: remembers which Settings screen is open. Android only exposes
   * another app's activity through the class name of a WINDOW_STATE_CHANGED
   * event — that is what makes the Device-admin guard fire instantly instead of
   * after a tree walk. Leaving an admin screen resets the Back counter.
   */
  private fun rememberSettingsActivity(event: AccessibilityEvent) {
    if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
    val pkg = try {
      event.packageName?.toString()
    } catch (error: Throwable) {
      null
    }
    if (pkg == null || pkg !in SETTINGS_PACKAGES) return
    val className = try {
      event.className?.toString()
    } catch (error: Throwable) {
      null
    }
    if (className.isNullOrEmpty()) return
    lastSettingsActivity = className
    val lower = className.lowercase()
    if (ADMIN_ACTIVITY_TOKENS.none { lower.contains(it) }) adminBackCount = 0
  }

  /** One Back per detection; after MAX_ADMIN_BACKS inside the window, go Home. */
  private fun pressBackOutOfAdminPage(now: Long) {
    if (now - lastAdminBackAt > ADMIN_BACK_WINDOW_MS) adminBackCount = 0
    adminBackCount += 1
    lastAdminBackAt = now
    if (adminBackCount > MAX_ADMIN_BACKS) {
      FocusGuardStore.logEvent(
        this, "strict_guard_home", null, "admin page survived $adminBackCount Back press(es) — going Home"
      )
      performGlobalAction(GLOBAL_ACTION_HOME)
    } else {
      performGlobalAction(GLOBAL_ACTION_BACK)
    }
  }

  /** The toast shown when the guard pushes the user out of a system page. */
  private fun guardLockedMessage(): String =
    if (FocusGuardStore.hasPin(this)) {
      FocusGuardStore.text(
        this,
        "Tavakkol is locked — enter the Partner PIN in the app.",
        "برنامه توکل قفل است — رمز همراه را در برنامه وارد کنید."
      )
    } else {
      FocusGuardStore.text(
        this,
        "Tavakkol protection is on — turn Protection off in the app first.",
        "محافظت توکل روشن است — ابتدا محافظت را در برنامه خاموش کنید."
      )
    }

  /**
   * Every visible label under [root], joined with spaces. Used only by the
   * strict-lock guard, which needs the page's wording ("Force stop", "Device
   * admin apps"), never the URL/input logic of [inspectTree].
   */
  private fun collectScreenText(root: AccessibilityNodeInfo): String {
    val builder = StringBuilder()
    val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
    queue.addLast(root to 0)
    var visited = 0

    while (queue.isNotEmpty() && visited < STRICT_MAX_NODES) {
      val (node, depth) = queue.removeFirst()
      visited += 1
      node.text?.toString()?.let { if (it.isNotBlank()) builder.append(it).append(' ') }
      node.contentDescription?.toString()?.let {
        if (it.isNotBlank()) builder.append(it).append(' ')
      }
      if (depth >= STRICT_MAX_DEPTH) continue
      for (index in 0 until node.childCount) {
        val child = try {
          node.getChild(index)
        } catch (error: Throwable) {
          null
        } ?: continue
        queue.addLast(child to depth + 1)
      }
    }
    return builder.toString()
  }

  private fun triggerBlock(packageName: String, reason: String, detail: String) {
    // Absolute safety net: never press BACK on our own setup screen.
    if (isOwnPackage(packageName)) return
    val now = System.currentTimeMillis()
    if (now - lastBlockAt < BLOCK_COOLDOWN_MS) return
    lastBlockAt = now
    FocusGuardStore.recordBlock(this, packageName, reason)
    FocusGuardStore.logEvent(
      this, "block_triggered", packageName, "action: BACK pressed ($reason: $detail)"
    )
    Log.i(TAG, "blocked $packageName ($reason: $detail)")

    val toast = when (reason) {
      REASON_DOMAIN ->
        FocusGuardStore.text(this, "Tavakkol: blocked $detail", "توکل: $detail مسدود شد")
      REASON_ADULT ->
        FocusGuardStore.text(this, "Tavakkol: adult content blocked", "توکل: محتوای بزرگسالان مسدود شد")
      else ->
        FocusGuardStore.text(this, "Tavakkol: blocked keyword", "توکل: کلمهٔ مسدودکننده پیدا شد")
    }
    Toast.makeText(this, toast, Toast.LENGTH_SHORT).show()

    // Immediate response, exactly as configured: one BACK closes the keyboard
    // (keyword) or leaves the page (domain).
    performGlobalAction(GLOBAL_ACTION_BACK)
    scheduleRecheck(packageName, 1)
  }

  /**
   * BACK once is often not enough: browsers keep the same tab, keyboards reopen.
   * Re-inspect shortly after and keep pressing BACK (up to MAX_RECHECKS) before
   * falling back to HOME, which always leaves the app.
   */
  private fun scheduleRecheck(packageName: String, attempt: Int) {
    handler.postDelayed({
      if (!enabled) return@postDelayed
      val foreground = currentPackage() ?: return@postDelayed
      if (isOwnPackage(foreground)) return@postDelayed
      if (foreground != packageName) {
        FocusGuardStore.logEvent(
          this, "block_recheck_clear", packageName,
          "recheck $attempt: app already left the screen"
        )
        return@postDelayed
      }
      val root = activeRoot() ?: return@postDelayed
      val stillBlocked = try {
        inspectTree(root, packageName) != null
      } catch (error: Throwable) {
        false
      } finally {
        recycleQuietly(root)
      }
      if (!stillBlocked) return@postDelayed

      if (attempt >= MAX_RECHECKS) {
        FocusGuardStore.logEvent(
          this, "block_recheck_home", packageName,
          "recheck $attempt: still blocked — pressing HOME"
        )
        performGlobalAction(GLOBAL_ACTION_HOME)
      } else {
        FocusGuardStore.logEvent(
          this, "block_recheck_back", packageName,
          "recheck $attempt: still blocked — pressing BACK again"
        )
        performGlobalAction(GLOBAL_ACTION_BACK)
        scheduleRecheck(packageName, attempt + 1)
      }
    }, RECHECK_DELAY_MS)
  }

  /**
   * True when OUR window is the active one on screen — the airtight version of
   * "ignore our own app". The IME (Gboard suggestion strip) fires text-changed
   * events whose package is the keyboard's, not ours, exactly while the user
   * edits the block lists in FocusBlocker; matching those would block our own
   * setup screen. So every keyword hit is checked against the live window list
   * before anything is pressed. [windows] is authoritative; the root of the
   * active window is only the fallback.
   */
  private fun ownWindowActive(): Boolean {
    try {
      for (window in windows) {
        if (!window.isActive) continue
        val root = try {
          window.root
        } catch (error: Throwable) {
          null
        } ?: continue
        val windowPackage = try {
          root.packageName?.toString()
        } finally {
          recycleQuietly(root)
        }
        if (isOwnPackage(windowPackage)) return true
      }
    } catch (error: Throwable) {
      // Fall through to the root-window check below.
    }
    val root = activeRoot() ?: return false
    return try {
      isOwnPackage(root.packageName?.toString())
    } finally {
      recycleQuietly(root)
    }
  }

  /** Joined text carried by the event itself, used when [AccessibilityEvent.getSource] is null. */
  private fun eventText(event: AccessibilityEvent): String? {
    val parts = event.text ?: return null
    if (parts.isEmpty()) return null
    return parts.joinToString(" ")
  }

  private fun safeSource(event: AccessibilityEvent): AccessibilityNodeInfo? = try {
    event.source
  } catch (error: Throwable) {
    null
  }

  private fun activeRoot(): AccessibilityNodeInfo? = try {
    rootInActiveWindow
  } catch (error: Throwable) {
    null
  }

  private fun currentPackage(): String? {
    val root = activeRoot() ?: return null
    return try {
      root.packageName?.toString()
    } finally {
      recycleQuietly(root)
    }
  }

  private fun recycleQuietly(node: AccessibilityNodeInfo) {
    try {
      @Suppress("DEPRECATION")
      node.recycle()
    } catch (error: Throwable) {
      // Already recycled by the framework on API 33+; safe to ignore.
    }
  }
}

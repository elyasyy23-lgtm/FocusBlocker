import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'

const SERVICE_PATH = process.env.SVC_PATH || new URL(
  '../modules/focus-guard/android/src/main/java/com/focusblocker/guard/FocusAccessibilityService.kt',
  import.meta.url,
)
const source = readFileSync(SERVICE_PATH, 'utf8')

function functionBody(src, signature, label) {
  const match = src.match(signature)
  assert.ok(match, `${label} signature is missing`)
  const open = src.indexOf('{', match.index + match[0].length)
  assert.notEqual(open, -1, `${label} body is missing`)
  let depth = 0
  for (let i = open; i < src.length; i += 1) {
    const ch = src[i]
    if (ch === '{') depth += 1
    if (ch === '}') {
      depth -= 1
      if (depth === 0) return src.slice(open + 1, i)
    }
  }
  assert.fail(`${label} body is unbalanced`)
}

function exactSet(text, declaration) {
  const escaped = declaration.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  const match = text.match(new RegExp(`${escaped}\\s*=\\s*setOf\\(([\\s\\S]*?)\\)`))
  assert.ok(match, `${declaration} block is missing`)
  return [...match[1].matchAll(/"([^"]+)"/g)].map((entry) => entry[1])
}

const inspectWindows = functionBody(
  source,
  /private fun inspectWindows\([\s\S]*?\):\s*Hit\?/,
  'inspectWindows()',
)
const inspectTree = functionBody(
  source,
  /private fun inspectTree\([\s\S]*?\):\s*TreeScan/,
  'inspectTree()',
)
const shouldFullScanBrowser = functionBody(
  source,
  /private fun shouldFullScanBrowser\([\s\S]*?\):\s*Boolean/,
  'shouldFullScanBrowser()',
)

test('browser candidate detection is package-independent and bounded', () => {
  assert.ok(source.includes('private fun assessBrowserCandidate('), 'assessBrowserCandidate() is missing')
  assert.ok(source.includes('private fun nodeSignals('), 'nodeSignals() is missing')
  assert.ok(source.includes('hasTopWideSingleLineUrlEditable'), 'top wide single-line URL/editable signal missing')
  assert.ok(source.includes('hasWebView'), 'WebView signal missing')
  assert.ok(source.includes('hasBrowserAffordance'), 'browser affordance signal missing')
  assert.ok(source.includes('score >= 3'), 'candidate threshold must be score >= 3')
  assert.ok(source.includes('score in 1..2'), 'ambiguous score range must be explicit')
  assert.ok(source.includes('isKnownBrowserPackage(packageName)'), 'known package bonus must remain non-required')
  assert.ok(
    source.includes('if (activeAssessment.hasConcreteUrlBar && domains.isNotEmpty())'),
    'ambiguous candidates may use domain only when a concrete URL bar exists',
  )
  assert.ok(!source.includes('org.telegram'), 'Telegram must never be added to browser packages/signals')
  // unknown third-party browser package must not be hardcoded as required support
  assert.ok(!source.includes('secure.explorer.web.browser'), 'unknown browser package must not be hardcoded')
})

test('full-screen collection reuses bounded walk and is gated to browser candidates', () => {
  assert.ok(inspectTree.includes('val fullScreenTexts = ArrayList<CharSequence>()'), 'full-screen text buffer is missing')
  assert.ok(inspectTree.includes('while (queue.isNotEmpty() && visited < maxNodes)'))
  assert.ok(inspectTree.includes('if (depth >= maxDepth) continue'))
  const start = inspectTree.indexOf('if (collectFullScreen) {')
  assert.notEqual(start, -1, 'full-screen collection must be gated by collectFullScreen')
  const rest = inspectTree.slice(start)
  const end = rest.indexOf('\n      }\n')
  assert.notEqual(end, -1, 'full-screen collection block is unbalanced')
  const collection = rest.slice(0, end)
  assert.ok(collection.includes('node.text?.toString()?.let { text ->'))
  assert.ok(collection.includes('node.contentDescription?.toString()?.let { text ->'))
  assert.equal((collection.match(/text\.isNotBlank\(\)/g) || []).length, 2)
  assert.equal((collection.match(/fullScreenTexts\.add\(text\)/g) || []).length, 2)
  // Trusted Chrome/Google widget: always full scan in foreground (v1.4.27 restore).
  assert.ok(shouldFullScanBrowser.includes('if (FULL_SCREEN_SCAN_PACKAGES.contains(packageName)) return true'), 'trusted browsers must always full-scan')
  // Unknown browsers keep conservative gating.
  assert.ok(shouldFullScanBrowser.includes('if (!windowChanged && !scanSignal) return false'), 'unknown browser full scan must gate on window change or scan signal')
  assert.ok(inspectWindows.includes('val allowFullScan = activeAssessment.isCandidate && gatedFullScan'))
  assert.ok(inspectWindows.includes('val allowTrustedLegacyScan = trustedFullScreen'))
  assert.ok(source.includes('private const val CANDIDATE_MAX_NODES = 600'))
  assert.ok(source.includes('private const val FULL_SCAN_MAX_DEPTH = 18'))
  assert.ok(source.includes('private const val MAX_DEPTH = 40'))
})

test('domain extraction is URL-bar only for unknown browsers; trusted full-screen packages may use screen text', () => {
  assert.ok(inspectTree.includes('val host = blockedHostIn(urlTexts)'), 'domain matching must use URL-bar texts only')
  assert.ok(inspectTree.includes('FULL_SCREEN_SCAN_PACKAGES.contains(packageName) && !concreteUrlBar'), 'trusted full-screen package screen-text domain fallback must be explicit')
  assert.ok(inspectTree.includes('blockedHostIn(urlTexts + fullScreenTexts.map { it.toString() })'), 'trusted full-screen packages may match domains visible in screen text (v1.4.27 restore)')
  assert.ok(inspectTree.includes('if (domains.isNotEmpty() && concreteUrlBar)'), 'domain gate requires concrete URL bar')
  assert.ok(inspectTree.includes('return TreeScan(Hit(REASON_DOMAIN, host, host)'), 'domain hit must stay host-only and content-free')
  assert.ok(source.includes('Never extract domain from arbitrary page content.'))
})

test('keyword and adult gate scans gated full-screen text without leaking content', () => {
  assert.ok(inspectTree.includes('keywordPatterns.isNotEmpty() || (collectFullScreen && adultPatterns.isNotEmpty())'))
  assert.ok(inspectTree.includes('if (keywordPatterns.isNotEmpty()) {'))
  assert.ok(inspectTree.includes('for (text in inputTexts) {'))
  const fullScreenStart = inspectTree.indexOf('if (collectFullScreen) {')
  assert.notEqual(fullScreenStart, -1, 'full-screen keyword/adult loop is missing')
  const fullScreenBlock = inspectTree.slice(fullScreenStart)
  const loopStart = fullScreenBlock.indexOf('for (text in fullScreenTexts) {')
  assert.notEqual(loopStart, -1, 'full-screen keyword/adult loop is missing')
  const loop = fullScreenBlock.slice(loopStart, loopStart + 500)
  assert.ok(loop.includes('if (matchesKeyword(text)) {'))
  assert.ok(loop.includes('if (matchesAdultKeyword(text)) REASON_ADULT else REASON_KEYWORD'))
  assert.ok(loop.includes('return TreeScan(Hit(reason, screenDetail, BLOCKED_CONTENT_LABEL)'))
  const blockedContent = source.match(/private const val BLOCKED_CONTENT_LABEL = "([^"]+)"/)
  assert.ok(blockedContent, 'BLOCKED_CONTENT_LABEL is missing')
  assert.equal(blockedContent[1], 'blocked content')
  assert.ok(!loop.includes('text.toString()'), 'full-screen hit must not carry matched page or search text')
})

test('full-scan gating allows edit/window change but not blind polling', () => {
  assert.ok(shouldFullScanBrowser.includes('if (!windowChanged && !scanSignal) return false'))
  assert.ok(shouldFullScanBrowser.includes('if (isKnownBrowserPackage(packageName)) return true'))
  assert.ok(shouldFullScanBrowser.includes('if (windowChanged) return true'))
  assert.ok(shouldFullScanBrowser.includes('return lastFullScanWindowKey == windowKey'))
})

test('unknown third-party browser is assessed by signals, not package allowlist', () => {
  // v1.4.35: the probe must reach the browser chrome (WebView depth 12-13,
  // title_url depth 15) instead of being capped at depth 10.
  assert.ok(inspectWindows.includes('inspectTree(roots[0].first, packageName, collectFullScreen = false, maxNodes = 140, maxDepth = PROBE_MAX_DEPTH, signalsOut = activeSignals)'))
  assert.ok(inspectWindows.includes('val allowFullScan = activeAssessment.isCandidate && gatedFullScan'))
  assert.ok(inspectWindows.includes('val allowPartialWebViewScan = !allowFullScan && !allowTrustedLegacyScan && gatedFullScan && activeAssessment.ambiguous && activeAssessment.hasWebView'))
  // v1.4.34: WebView candidates scan deeper (results pages hide blocked text
  // at depth 24-29); non-WebView candidates keep the cheap 18-cap.
  assert.ok(inspectWindows.includes('maxDepth = fullScanDepth'), 'candidate full scan must use the depth variable')
  assert.ok(
    inspectWindows.includes('if (activeAssessment.hasWebView) FULL_SCAN_MAX_DEPTH_WEBVIEW else FULL_SCAN_MAX_DEPTH'),
    'WebView candidates must scan to FULL_SCAN_MAX_DEPTH_WEBVIEW',
  )
  assert.ok(source.includes('private const val FULL_SCAN_MAX_DEPTH_WEBVIEW = 30'))
  assert.ok(inspectWindows.includes('!isKnownBrowserPackage(packageName)'))
  assert.ok(source.includes('private const val MAX_WINDOWS = 3'))
  assert.ok(source.includes('private const val WINDOW_MAX_NODES = 150'))
  assert.ok(source.includes('private const val MAX_WINDOW_TOTAL_NODES = 450'))
  assert.ok(source.includes('val trustedForegroundBrowser = windowPackage?.let { FULL_SCREEN_SCAN_PACKAGES.contains(it) } == true'), 'deep full-screen scan only in trusted browser foreground')
  assert.ok(
    source.includes('if (trustedForegroundBrowser && !windowChanged && !editEvent && now - lastScanAt < SCAN_INTERVAL_MS)'),
    'trusted foreground scan is rate-limited',
  )
})

test('ambiguous WebView custom browser gets partial full-screen keyword scan but no domain from body', () => {
  assert.ok(inspectWindows.includes('activeAssessment.ambiguous && activeAssessment.hasWebView'))
  // full-screen collection feeds keyword/adult scan; domain still requires concreteUrlBar
  assert.ok(source.includes('if (domains.isNotEmpty() && concreteUrlBar) {'))
  assert.ok(source.includes('Never extract domain from arbitrary page content'))
  // scan can run for candidate OR partial webview scan
  assert.ok(inspectWindows.includes('if (allowFullScan || allowPartialWebViewScan) {'))
})

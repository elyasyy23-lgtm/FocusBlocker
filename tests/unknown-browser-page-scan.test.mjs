import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'

// Regression suite for the three Stage-1 fixes (v1.4.34), born from a real
// device discrepancy: Web Browser Lite showed a Google results page full of
// blocked words (depth 24-29) and blocked hosts (pornhub.com, luticlip.com)
// with no kick-out, while pasting the same keyword into a search field blocked
// instantly (the input fast path has no depth limit).
//
// Measured facts these tests pin down (uiautomator dump, 332 nodes):
//   - blocked texts sat at accessibility depth 24-29
//   - the old unknown-browser cap (FULL_SCAN_MAX_DEPTH = 18) saw only the
//     page title (depth 15) and "Search Results" (depth 18)
//   - the top bar id is `main_title_url` (a title TextView, not in URL_BAR_HINTS)
//   - blocked hosts appeared as VISIBLE link text, never as the page URL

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
const blockedHostIn = functionBody(
  source,
  /private fun blockedHostIn\([\s\S]*?\):\s*String\?/,
  'blockedHostIn()',
)

test('fix 1: WebView candidates scan deep enough to reach results-page content', () => {
  // 30 covers the measured depth 29 with margin; the old 18-cap could not.
  const webviewCap = source.match(/FULL_SCAN_MAX_DEPTH_WEBVIEW\s*=\s*(\d+)/)
  assert.ok(webviewCap, 'FULL_SCAN_MAX_DEPTH_WEBVIEW constant is missing')
  assert.ok(Number(webviewCap[1]) >= 30, 'WebView scan depth must be >= 30 (measured dirty depth 29)')
  // The generic unknown-browser cap stays 18 for non-WebView candidates.
  assert.ok(source.includes('private const val FULL_SCAN_MAX_DEPTH = 18'))
  // Depth choice must depend on the WebView signal, taken from the probe.
  assert.ok(
    inspectWindows.includes('if (activeAssessment.hasWebView) FULL_SCAN_MAX_DEPTH_WEBVIEW else FULL_SCAN_MAX_DEPTH'),
    'full-scan depth must branch on activeAssessment.hasWebView',
  )
  assert.ok(inspectWindows.includes('maxDepth = fullScanDepth'), 'inspectTree call must use fullScanDepth')
  // Trusted Chrome/Google path keeps MAX_DEPTH = 40 (unchanged behaviour).
  assert.ok(source.includes('private const val MAX_DEPTH = 40'))
})

test('fix 2: top-bar title ids count as URL bars so a shown URL is domain-checked', () => {
  const start = source.indexOf('URL_BAR_HINTS = arrayOf(')
  assert.notEqual(start, -1, 'URL_BAR_HINTS is missing')
  const end = source.indexOf('\n    )', start)
  assert.notEqual(end, -1, 'URL_BAR_HINTS block is unterminated')
  // Strip // comments so prose parentheses cannot truncate the block.
  const block = source.slice(start, end).replace(/\/\/[^\n]*/g, '')
  const hints = [...block.matchAll(/"([^"]+)"/g)].map((entry) => entry[1])
  assert.ok(hints.includes('title_url'), 'URL_BAR_HINTS must cover `..._title_url` top bars (Web Browser Lite)')
  assert.ok(!hints.includes('url'), 'a bare "url" hint would match unrelated resource ids')
  assert.ok(hints.length <= 12, 'URL bar hints must stay a bounded list')
  // The title node flows into urlTexts → the concrete-URL-bar domain path.
  assert.ok(inspectTree.includes('nodeIsUrlBar'), 'url-bar node detection must feed urlTexts')
  assert.ok(inspectTree.includes('if (domains.isNotEmpty() && concreteUrlBar)'), 'domain gate requires concrete URL bar')
})

test('fix 3: candidate browsers match blocked hosts visible in page text', () => {
  assert.ok(
    inspectTree.includes('assessment.isCandidate'),
    'page-text domain match must be limited to assessed browser candidates',
  )
  assert.ok(
    inspectTree.includes('blockedHostIn(fullScreenTexts.map { it.toString() })'),
    'candidate page-text domain match must walk full-screen texts',
  )
  assert.ok(
    inspectTree.includes('!FULL_SCREEN_SCAN_PACKAGES.contains(packageName)'),
    'candidate page-text domain match must not duplicate the trusted Chrome/Google path',
  )
  assert.ok(inspectTree.includes('collectFullScreen && assessment.isCandidate'), 'must only run during a full scan')
  // Domain hits keep the host-only Hit shape used by every other domain path.
  assert.ok(inspectTree.includes('return TreeScan(Hit(REASON_DOMAIN, host, host)'))
  // The trusted-package screen-text path stays as it was (v1.4.27).
  assert.ok(inspectTree.includes('blockedHostIn(urlTexts + fullScreenTexts.map { it.toString() })'))
})

test('blocked host matching checks every host in a text, not only the first', () => {
  assert.ok(blockedHostIn.includes('HOST_PATTERN.findAll(raw)'), 'blockedHostIn must scan all hosts per text')
  assert.ok(!blockedHostIn.includes('HOST_PATTERN.find(raw)'), 'first-host-only matching regresses multi-host link texts')
  assert.ok(blockedHostIn.includes('host == domain || host.endsWith(".$domain")'), 'suffix domain rule must remain exact/ends-with')
})

test('input fast path stays intact (field paste must keep blocking at any depth)', () => {
  // The path that made the original ADB test pass must not regress while the
  // page-scan path is fixed.
  assert.ok(source.includes('event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED'))
  assert.ok(source.includes('val isField = isTextField(source)'))
  assert.ok(source.includes('if (isField || isTextChange)'), 'field/text-change fast path gate must remain')
})

test('fix 4 (v1.4.35): probe reaches the browser chrome before classifying', () => {
  // Measured on the same live results page after v1.4.34 shipped:
  //   - WebView nodes sit at accessibility depth 12-13
  //   - the top-bar title id `main_title_url` sits at depth 15
  //   - the back/forward/nav ids sit at depth 11
  // A probe capped at depth 10 saw NONE of them -> score 0 -> not a candidate
  // -> full scan never ran, so the v1.4.34 depth/domain fixes were unreachable.
  const probeDepth = source.match(/PROBE_MAX_DEPTH\s*=\s*(\d+)/)
  assert.ok(probeDepth, 'PROBE_MAX_DEPTH constant is missing')
  assert.ok(Number(probeDepth[1]) >= 16, 'probe depth must reach the measured title (15) and WebView (12-13)')
  assert.ok(
    inspectWindows.includes('maxNodes = 140, maxDepth = PROBE_MAX_DEPTH, signalsOut = activeSignals'),
    'active probe must use PROBE_MAX_DEPTH (not the old depth 10 cap)',
  )
  assert.ok(
    !inspectWindows.includes('maxNodes = 140, maxDepth = 10, signalsOut = activeSignals'),
    'active probe must not be capped at depth 10',
  )
  // Classification stays on the probe signals: url hint/top-wide (+3), WebView (+2), affordance (+1).
  assert.ok(source.includes('if (hasUrlHint || hasTopWide) score += 3'))
  assert.ok(source.includes('if (hasWebView) score += 2'))
  assert.ok(source.includes('val isCandidate = score >= 3'))
})

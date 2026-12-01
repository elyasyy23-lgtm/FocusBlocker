import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'

const SERVICE_PATH = new URL(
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

const inspectTree = functionBody(
  source,
  /private fun inspectTree\(\s*root:\s*AccessibilityNodeInfo,\s*packageName:\s*String\s*\):\s*Hit\?/,
  'inspectTree()',
)

test('full-screen scanning is scoped to Google app and Chrome only', () => {
  const packages = exactSet(source, 'private val FULL_SCREEN_SCAN_PACKAGES')
  assert.deepEqual([...new Set(packages)], [
    'com.google.android.googlequicksearchbox',
    'com.android.chrome',
  ])
  assert.ok(
    inspectTree.includes('val scanFullScreen = packageName in FULL_SCREEN_SCAN_PACKAGES'),
    'scanFullScreen must derive only from the scoped package set',
  )
  assert.equal(
    (inspectTree.match(/scanFullScreen\s*=/g) || []).length,
    1,
    'scanFullScreen must not be reassigned or enabled for other packages',
  )
  assert.ok(
    inspectTree.includes(
      'if (packageName == "com.google.android.googlequicksearchbox") DETAIL_SCREEN_TEXT else DETAIL_PAGE_TEXT',
    ),
    'Google must use screen text detail and Chrome must use page text detail',
  )
  assert.ok(!source.includes('org.telegram'), 'Telegram must never be added to full-screen scanning')
})

test('full-screen collection reuses the bounded tree walk and stays gated', () => {
  assert.ok(
    inspectTree.includes('val fullScreenTexts = ArrayList<CharSequence>()'),
    'full-screen text buffer is missing',
  )
  assert.ok(inspectTree.includes('while (queue.isNotEmpty() && visited < MAX_NODES)'))
  assert.ok(inspectTree.includes('if (depth >= MAX_DEPTH) continue'))

  const start = inspectTree.indexOf('if (scanFullScreen) {')
  assert.notEqual(start, -1, 'full-screen collection must be gated by scanFullScreen')
  const rest = inspectTree.slice(start)
  const end = rest.indexOf('\n      }\n')
  assert.notEqual(end, -1, 'full-screen collection block is unbalanced')
  const collection = rest.slice(0, end)

  assert.ok(collection.includes('node.text?.toString()?.let { text ->'))
  assert.ok(collection.includes('node.contentDescription?.toString()?.let { text ->'))
  assert.equal((collection.match(/text\.isNotBlank\(\)/g) || []).length, 2)
  assert.equal((collection.match(/fullScreenTexts\.add\(text\)/g) || []).length, 2)
})

test('domain gate accepts full-screen URL text only for scoped apps', () => {
  assert.ok(
    inspectTree.includes('domains.isNotEmpty() && (hasUrlBar || isBrowser || scanFullScreen)'),
    'domain gate must allow full-screen text only when scanFullScreen is true',
  )
  assert.ok(
    inspectTree.includes('blockedHostIn(urlTexts + fullScreenTexts.map { it.toString() })'),
    'domain matching must scan collected full-screen text alongside URL text',
  )
  assert.ok(
    inspectTree.includes('return Hit(REASON_DOMAIN, host, host)'),
    'domain hit must stay host-only and content-free',
  )
})

test('keyword and adult gate scans scoped full-screen text without leaking content', () => {
  assert.ok(
    inspectTree.includes('keywordPatterns.isNotEmpty() || (scanFullScreen && adultPatterns.isNotEmpty())'),
    'adult patterns must activate the gate for full-screen scanning even without user keywords',
  )
  assert.ok(
    inspectTree.includes('if (keywordPatterns.isNotEmpty()) {\n        for (text in inputTexts) {'),
    'input-text loop must stay guarded by user keyword patterns',
  )

  const fullScreenStart = inspectTree.indexOf('if (scanFullScreen) {\n        for (text in fullScreenTexts) {')
  assert.notEqual(fullScreenStart, -1, 'full-screen keyword/adult loop is missing')
  const fullScreenLoop = inspectTree.slice(fullScreenStart)
  assert.ok(fullScreenLoop.includes('if (matchesKeyword(text)) {'))
  assert.ok(fullScreenLoop.includes('if (matchesAdultKeyword(text)) REASON_ADULT else REASON_KEYWORD'))
  assert.ok(fullScreenLoop.includes('return Hit(reason, screenDetail, BLOCKED_CONTENT_LABEL)'))

  const blockedContent = source.match(/private const val BLOCKED_CONTENT_LABEL = "([^"]+)"/)
  assert.ok(blockedContent, 'BLOCKED_CONTENT_LABEL is missing')
  assert.equal(blockedContent[1], 'blocked content')
  assert.ok(
    !fullScreenLoop.includes('text.toString()'),
    'full-screen hit must not carry matched page or search text',
  )
})

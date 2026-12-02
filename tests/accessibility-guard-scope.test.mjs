import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'

const SERVICE_PATH = new URL(
  '../modules/focus-guard/android/src/main/java/com/focusblocker/guard/FocusAccessibilityService.kt',
  import.meta.url,
)
const EN_STRINGS = new URL(
  '../modules/focus-guard/android/src/main/res/values/strings.xml',
  import.meta.url,
)
const FA_STRINGS = new URL(
  '../modules/focus-guard/android/src/main/res/values-fa/strings.xml',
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

function stringArray(src, name) {
  const match = src.match(
    new RegExp(`private val ${name} = arrayOf\\(([\\s\\S]*?)\\n    \\)`),
  )
  assert.ok(match, `${name} declaration is missing`)
  return [...match[1].matchAll(/"([^"]+)"/g)].map((entry) => entry[1])
}

function serviceLabel(file) {
  const xml = readFileSync(file, 'utf8')
  const match = xml.match(
    /<string name="focus_guard_service_label">([^<]*)<\/string>/,
  )
  assert.ok(match, `focus_guard_service_label is missing in ${file.pathname}`)
  return match[1]
}

const guardBody = functionBody(
  source,
  /private fun guardAccessibilityServiceSettings\(\s*event:\s*AccessibilityEvent\s*\):\s*Boolean/,
  'guardAccessibilityServiceSettings()',
)

const pageBody = functionBody(
  source,
  /internal fun isOurServiceDetailPage\(screenText: String\): Boolean/,
  'isOurServiceDetailPage()',
)

test('the accessibility guard stays Protection-gated and settings-scoped', () => {
  assert.match(
    guardBody,
    /if \(!FocusGuardStore\.isEnabled\(this\)\) return false/,
    'guard must do nothing while Protection is OFF',
  )
  assert.ok(
    guardBody.includes('if (pkg != "com.android.settings") return false'),
    'guard must only run for the Settings package',
  )
  assert.ok(
    guardBody.includes('val onAccessibilityHost = activity.contains("accessibility") ||'),
    'guard must accept the accessibility screen host',
  )
  assert.ok(
    guardBody.includes('activity.endsWith(".subsettings")'),
    'guard must accept the Settings SubSettings host MIUI uses for the detail page',
  )
  assert.ok(
    guardBody.includes('if (!onAccessibilityHost) return false'),
    'guard must only run on Accessibility screens',
  )
  assert.ok(
    !guardBody.includes('activity.contains("service")'),
    'the host check must stay a name match, not a broad heuristic',
  )
  assert.ok(
    guardBody.includes('if (!isOurPage) return false'),
    'guard must bail out unless the page is classified as our own',
  )
  assert.ok(
    guardBody.includes('performGlobalAction(GLOBAL_ACTION_BACK)'),
    'guard must leave the page with Back, not by killing Settings',
  )
})

test('the old broad Settings heuristics are gone', () => {
  assert.ok(
    !guardBody.includes('activity.contains("service") || activity.contains("detail")'),
    'the old activity-name heuristic must not come back',
  )
  assert.ok(
    !guardBody.includes('hasTavakkolGuardText'),
    'the old substring "tavakkol guard" screen scan must not come back',
  )
  assert.equal(
    guardBody.includes('ADMIN_PAGE_TOKENS'),
    false,
    'the device-admin token set must not leak into the accessibility guard',
  )
  assert.equal(
    (guardBody.match(/performGlobalAction\(/g) || []).length,
    1,
    'exactly one Back action per blocked page',
  )
})

test('classification requires our shipped label and a detail-only row', () => {
  assert.ok(
    pageBody.includes('OUR_SERVICE_LABELS'),
    'classification must be anchored on our own service label',
  )
  assert.ok(
    pageBody.includes('if (LIST_PAGE_TOKENS.any'),
    'the services list must be an explicit veto',
  )

  const returnBlock = pageBody.slice(pageBody.indexOf('return text.contains'))
  assert.ok(returnBlock.length > 0, 'positive detail-row check is missing')

  const literals = [...returnBlock.matchAll(/"([^"\n]+)"/g)].map((m) => m[1])
  const labelAnchored = literals.filter((lit) => lit.includes('$label'))
  const allowList = ['app info', 'اطلاعات برنامه']

  assert.ok(
    labelAnchored.length >= 4,
    'at least four detail markers must be anchored on the label',
  )
  for (const literal of literals) {
    if (labelAnchored.includes(literal)) continue
    assert.ok(
      allowList.includes(literal),
      `generic marker "${literal}" would widen the guard beyond our own page`,
    )
  }
})

test('labelled markers cover the English and Persian Settings wording', () => {
  const literals = [...pageBody.matchAll(/"([^"\n]+)"/g)].map((m) => m[1])
  for (const expected of [
    'use $label',
    'استفاده از $label',
    '$label shortcut',
    'میان بر $label',
  ]) {
    assert.ok(
      literals.includes(expected),
      `detail marker ${JSON.stringify(expected)} is missing`,
    )
  }
})

test('the label constants match the shipped Android resources', () => {
  const labels = stringArray(source, 'OUR_SERVICE_LABELS')
  assert.deepEqual(labels, [serviceLabel(EN_STRINGS), serviceLabel(FA_STRINGS)])

  const listTokens = stringArray(source, 'LIST_PAGE_TOKENS')
  assert.deepEqual(listTokens, ['downloaded apps', 'برنامه‌های بارگیری‌شده'])
})

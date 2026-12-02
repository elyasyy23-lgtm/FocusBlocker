import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'

const DEBUG_LOG = new URL('../src/components/DebugLogSection.js', import.meta.url)
const I18N = new URL('../src/i18n.js', import.meta.url)
const MODULE = new URL('../modules/focus-guard/index.js', import.meta.url)
const NATIVE = new URL(
  '../modules/focus-guard/android/src/main/java/com/focusblocker/guard/FocusGuardModule.kt',
  import.meta.url,
)

const debugLog = readFileSync(DEBUG_LOG, 'utf8')
const i18n = readFileSync(I18N, 'utf8')

const REMOVED_KEYS = [
  'Battery optimization',
  'battery optimization on (kill risk)',
  'battery optimization off (safe)',
  'battery unrestricted',
  'battery RESTRICTED — Android may kill the guard',
  'Exclude from battery optimization',
  'Confirm the system dialog so Android stops killing the guard.',
  'Could not open the battery dialog.',
]

test('Logs & Reports no longer show battery-optimization state or the exclude button', () => {
  for (const key of REMOVED_KEYS) {
    assert.equal(
      debugLog.includes(key),
      false,
      `DebugLogSection.js must not render ${JSON.stringify(key)}`,
    )
  }
  assert.equal(
    debugLog.includes('batteryOptimizationIgnored'),
    false,
    'the health line must not read the battery-optimization flag',
  )
  assert.equal(
    debugLog.includes('requestIgnoreBatteryOptimizations'),
    false,
    'the Logs screen must not offer the battery-optimization shortcut',
  )
})

test('the removed battery strings are gone from the dictionary too', () => {
  for (const key of REMOVED_KEYS) {
    assert.equal(
      i18n.includes(key),
      false,
      `i18n.js still carries the dead key ${JSON.stringify(key)}`,
    )
  }
})

test('battery-optimization capability itself is preserved', () => {
  const moduleSource = readFileSync(MODULE, 'utf8')
  assert.ok(
    moduleSource.includes('export async function requestIgnoreBatteryOptimizations'),
    'native battery dialog entry point must stay available',
  )
  const nativeSource = readFileSync(NATIVE, 'utf8')
  assert.ok(
    nativeSource.includes('"batteryOptimizationIgnored"'),
    'the health payload must keep reporting the real battery flag',
  )
})

test('Logs & Reports keep the guard health signal it is meant to show', () => {
  for (const kept of [
    'Accessibility: {{state}}',
    'Guard bound: {{state}}',
    'Foreground service: {{state}}',
    'Watchdog: {{state}}',
    'checked via {{source}}',
  ]) {
    assert.ok(
      debugLog.includes(kept),
      `health line lost ${JSON.stringify(kept)}`,
    )
  }
})

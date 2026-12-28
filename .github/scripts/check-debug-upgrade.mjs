// Run on a disposable emulator after exercising the older Debug build.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { join } from 'node:path'

const [channel, serial, apk] = process.argv.slice(2)
assert(['tv', 'mobile'].includes(channel) && /^emulator-\d+$/.test(serial) && apk,
  'Usage: node .github/scripts/check-debug-upgrade.mjs <tv|mobile> <emulator-PORT> <new-debug.apk>')
const sdk = process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT
assert(sdk, 'Set ANDROID_HOME to the Android SDK')
const pkg = channel === 'tv' ? 'app.cineark.tv.debug' : 'app.cineark.app.debug'
function run(tool, args) {
  const binary = join(sdk, tool + (process.platform === 'win32' ? '.exe' : ''))
  return execFileSync(binary, args, { encoding: 'utf8', maxBuffer: 16 << 20, timeout: 120000 }).trim()
}
const adb = (...args) => run('platform-tools/adb', ['-s', serial, ...args])
const shell = (...args) => adb('shell', ...args)
const code = () => Number(shell('dumpsys', 'package', pkg).match(/\bversionCode=(\d+)/)?.[1])
const badging = run('build-tools/35.0.0/aapt', ['dump', 'badging', apk])
const candidate = badging.match(/^package: name='([^']+)' versionCode='(\d+)'/)
assert.equal(candidate?.[1], pkg)
assert.match(badging, /^application-debuggable\s*$/m)
assert.equal(shell('getprop', 'ro.kernel.qemu'), '1')
const before = code()
const after = Number(candidate[2])
assert(before > 0 && after > before, 'Install and exercise an older Debug build first')
const identity = 'shared_prefs/cineark_device_identity.xml'
const prefs = [identity, 'shared_prefs/cineark_settings.xml', 'shared_prefs/cineark_active_account.xml']
const db = ['databases/auth.db', 'databases/playback_state.db']
function hashes(paths) {
  return shell('run-as', pkg, 'sha256sum', ...paths).split(/\r?\n/).map(line => {
    assert.match(line, /^[a-f0-9]{64}\s/)
    return line.slice(0, 64)
  })
}

shell('am', 'force-stop', pkg)
const files = shell('run-as', pkg, 'ls', 'databases').split(/\s+/)
const paths = [...prefs, ...db, ...db.map(f => f + '-wal').filter(f => files.includes(f.slice('databases/'.length)))]
const original = hashes(paths)
assert.equal(original.length, paths.length)
assert.match(adb('install', '-r', '-t', apk), /Success/)
assert.equal(code(), after)
const updated = hashes(paths)
for (const [i, file] of paths.entries()) assert(original[i] === updated[i], 'Changed on install: ' + file)
const start = shell('am', 'start', '-W', '-n', pkg + '/app.cineark.tv.app.MainActivity')
assert.match(start, /Status: ok/)
await new Promise(resolve => setTimeout(resolve, 3000))
assert(shell('pidof', pkg), 'Application exited after launch')
assert(hashes([identity])[0] === original[0], 'Device identity changed after launch')
console.log(pkg, before + ' -> ' + after, paths.length + ' files preserved, launch and identity OK')

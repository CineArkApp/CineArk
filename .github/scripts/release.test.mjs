import { verifySigner, validateVersion } from './release-policy.mjs'
import { createHash } from 'node:crypto'
import assert from 'node:assert/strict'
import { execFileSync, spawnSync } from 'node:child_process'
import { readFileSync, existsSync, mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import test from 'node:test'
import { fileURLToPath } from 'node:url'

function uploaded(dir, assets) {
  return assets.map(asset => ({
    ...asset, state: 'uploaded',
    digest: 'sha256:' + createHash('sha256').update(readFileSync(join(dir, asset.name))).digest('hex'),
  }))
}

test('pin the initial signer and preserve it across releases and rollback', () => {
  const pin = 'a'.repeat(64)
  const other = 'b'.repeat(64)
  const output = 'Signer #1 certificate SHA-256 digest: ' + pin + '\r\n'
  const previous = { certificateSha256: pin }
  assert.equal(verifySigner(output, pin.toUpperCase()), pin)
  assert.equal(verifySigner(output, pin.match(/../g).join(':')), pin)
  assert.equal(verifySigner(output, pin.match(/../g).join(' ')), pin)
  assert.equal(verifySigner(output, pin, previous), pin)
  for (const invalid of [undefined, '', 'abcd', other]) {
    assert.throws(() => verifySigner(output, invalid))
  }
  assert.throws(() => verifySigner(output, pin, {}))
  assert.throws(() => verifySigner(output.replace(pin, other), other, previous))
  assert.throws(() => verifySigner(output + output.replace('#1', '#2'), pin))
  assert.throws(() => verifySigner('Signer #1 certificate DN: CN=Android Debug, O=Android\n' + output, pin))
})

test('a rollback does not permit reusing the withdrawn version code', () => {
  const highest = { channel: 'tv', packageName: 'app.cineark.tv', versionCode: 19 }
  const check = code => validateVersion('tv', highest.packageName, code, highest)
  for (const code of [17, 18, 19]) assert.throws(() => check(code))
  check(20)
  validateVersion('mobile', 'app.cineark.app', 1)
})

const script = fileURLToPath(new URL('./release.mjs', import.meta.url))
const tag = 'mobile-v0.1.11'
const element = { versionName: '0.1.11', versionCode: 12, filters: [] }
const metadata = { applicationId: 'app.cineark.app', variantName: 'release', elements: [element, element] }

for (const [reason, doc, candidate, priorCode] of [
  ['wrong application', { ...metadata, applicationId: 'app.cineark.tv' }, tag],
  ['wrong channel tag', metadata, 'tv-v0.1.11'],
  ['missing package', { ...metadata, elements: [element] }, tag],
  ['lower version', metadata, tag, 13],
  ['same version', metadata, tag, 12],
  ['missing ABI filters', metadata, tag],
]) {
  test('rejects ' + reason + ' before staging', t => {
    const cwd = mkdtempSync(join(tmpdir(), 'cineark-release-'))
    t.after(() => rmSync(cwd, { recursive: true, force: true }))
    const output = join(cwd, 'app-mobile/build/outputs/apk/release')
    mkdirSync(output, { recursive: true })
    writeFileSync(join(output, 'output-metadata.json'), JSON.stringify(doc))
    const args = [script, 'mobile', candidate, '--stage']
    if (priorCode) {
      writeFileSync(join(cwd, 'previous.json'), JSON.stringify({
        channel: 'mobile', packageName: metadata.applicationId, versionCode: priorCode,
      }))
      args.push('previous.json')
    }
    const run = spawnSync(process.execPath, args, {
      cwd, encoding: 'utf8', env: { ...process.env, ANDROID_HOME: cwd },
    })
    assert.equal(run.status, 1)
    assert.match(run.stderr, /AssertionError/)
    assert.equal(existsSync(join(cwd, 'dist')), false)
  })
}

test('rejects previous manifest with wrong channel or package', t => {
  for (const prev of [
    { channel: 'tv', packageName: 'app.cineark.app', versionCode: 11 },
    { channel: 'mobile', packageName: 'app.cineark.tv', versionCode: 11 },
  ]) {
    const cwd = mkdtempSync(join(tmpdir(), 'cineark-release-prev-'))
    t.after(() => rmSync(cwd, { recursive: true, force: true }))
    const output = join(cwd, 'app-mobile/build/outputs/apk/release')
    mkdirSync(output, { recursive: true })
    writeFileSync(join(output, 'output-metadata.json'), JSON.stringify(metadata))
    writeFileSync(join(cwd, 'previous.json'), JSON.stringify(prev))
    const run = spawnSync(process.execPath, [script, 'mobile', tag, '--stage', 'previous.json'], {
      cwd, encoding: 'utf8', env: { ...process.env, ANDROID_HOME: cwd },
    })
    assert.equal(run.status, 1)
    assert.match(run.stderr, /AssertionError/)
    assert.equal(existsSync(join(cwd, 'dist')), false)
  }
})

test('verify-release checks stable and prerelease published assets strictly', t => {
  const cwd = mkdtempSync(join(tmpdir(), 'cineark-verify-'))
  t.after(() => rmSync(cwd, { recursive: true, force: true }))
  const dist = join(cwd, 'dist')
  mkdirSync(dist, { recursive: true })
  const apk64 = 'CineArk-v0.1.11-tv-arm64-v8a.apk'
  const apk32 = 'CineArk-v0.1.11-tv-armeabi-v7a.apk'
  writeFileSync(join(dist, apk64), 'arm64-bytes')
  writeFileSync(join(dist, apk32), 'arm32-bytes')
  writeFileSync(join(dist, 'SHA256SUMS.txt'), 'sums')
  writeFileSync(join(dist, 'tv.json'), '{"schemaVersion":1}')
  writeFileSync(join(dist, 'tv.md'), '# CineArk TV')

  const valid = {
    tagName: 'tv-v0.1.11',
    isDraft: false,
    isPrerelease: false,
    assets: [
      { name: apk64, size: 11 },
      { name: apk32, size: 11 },
      { name: 'SHA256SUMS.txt', size: 4 },
      { name: 'tv.json', size: 19 },
    ],
  }
  valid.assets = uploaded(dist, valid.assets)
  const pubFile = join(cwd, 'published.json')
  writeFileSync(pubFile, JSON.stringify(valid))
  const ok = spawnSync(process.execPath, [script, 'tv', 'tv-v0.1.11', '--verify-release', pubFile], {
    cwd, encoding: 'utf8',
  })
  assert.equal(ok.status, 0, ok.stderr)

  for (const bad of [
    ...valid.assets.flatMap(asset => [
      { ...asset, digest: 'sha256:' + '0'.repeat(64) },
      { ...asset, digest: undefined },
      { ...asset, state: 'open' },
    ].map(changed => ({ ...valid, assets: valid.assets.map(a => a === asset ? changed : a) }))),
    { ...valid, assets: [...valid.assets, valid.assets[0]] },
    { ...valid, isDraft: true },
    { ...valid, isPrerelease: true },
    { ...valid, tagName: 'mobile-v0.1.11' },
    { ...valid, assets: valid.assets.slice(0, 3) }, // missing tv.json
    { ...valid, assets: valid.assets.filter(a => a.name !== apk32) }, // missing one ABI
    { ...valid, assets: valid.assets.filter(a => a.name !== 'SHA256SUMS.txt') }, // missing checksum
    { ...valid, assets: valid.assets.map(a => a.name === apk64 ? { ...a, size: 9 } : a) }, // truncated
    { ...valid, assets: [...valid.assets, { name: 'CineArk-v0.1.11-mobile-aarch64.apk', size: 1 }] }, // cross-client
  ]) {
    writeFileSync(pubFile, JSON.stringify(bad))
    const fail = spawnSync(process.execPath, [script, 'tv', 'tv-v0.1.11', '--verify-release', pubFile], {
      cwd, encoding: 'utf8',
    })
    assert.equal(fail.status, 1)
    assert.match(fail.stderr, /AssertionError/)
  }

  // A wrong artifact must fail even if local and uploaded names and bytes agree.
  const other = 'CineArk-v0.1.11-mobile-armv7.apk'
  writeFileSync(join(dist, other), 'arm32-bytes')
  rmSync(join(dist, apk32))
  writeFileSync(pubFile, JSON.stringify({
    ...valid, assets: valid.assets.map(a => a.name === apk32 ? { ...a, name: other } : a),
  }))
  assert.equal(spawnSync(process.execPath, [script, 'tv', 'tv-v0.1.11', '--verify-release', pubFile], { cwd }).status, 1)

  // Prerelease must not expect or include stable manifest JSON.
  const preDist = mkdtempSync(join(tmpdir(), 'cineark-verify-pre-'))
  t.after(() => rmSync(preDist, { recursive: true, force: true }))
  mkdirSync(join(preDist, 'dist'), { recursive: true })
  writeFileSync(join(preDist, 'dist/CineArk-v0.1.12-beta.1-mobile-aarch64.apk'), '64')
  writeFileSync(join(preDist, 'dist/CineArk-v0.1.12-beta.1-mobile-armv7.apk'), '32')
  writeFileSync(join(preDist, 'dist/SHA256SUMS.txt'), 's')
  const prePub = join(preDist, 'published.json')
  writeFileSync(prePub, JSON.stringify({
    tagName: 'mobile-v0.1.12-beta.1',
    isDraft: false,
    isPrerelease: true,
    assets: uploaded(join(preDist, 'dist'), [
      { name: 'CineArk-v0.1.12-beta.1-mobile-aarch64.apk', size: 2 },
      { name: 'CineArk-v0.1.12-beta.1-mobile-armv7.apk', size: 2 },
      { name: 'SHA256SUMS.txt', size: 1 },
    ]),
  }))
  const preOk = spawnSync(process.execPath, [script, 'mobile', 'mobile-v0.1.12-beta.1', '--verify-release', prePub], {
    cwd: preDist, encoding: 'utf8',
  })
  assert.equal(preOk.status, 0, preOk.stderr)
})

test('atomic channel switch preserves historical code on rollback and rejects late updates', t => {
  const cwd = mkdtempSync(join(tmpdir(), 'cineark-channel-'))
  t.after(() => rmSync(cwd, { recursive: true, force: true }))
  const opts = { cwd, encoding: 'utf8', env: { ...process.env, RUNNER_TEMP: cwd } }
  const git = (...args) => execFileSync('git', args, opts).trim()
  git('init', '--quiet')
  git('config', 'user.email', 'test@example.invalid')
  git('config', 'user.name', 'Local test')
  writeFileSync(join(cwd, 'unrelated'), 'do not ship')
  git('add', 'unrelated')
  mkdirSync(join(cwd, 'dist'))
  const build = fileURLToPath(new URL('./channel-commit.mjs', import.meta.url))
  const ref = 'refs/heads/updates-tv'
  const make = (versionCode, previous) => {
    const manifest = { channel: 'tv', packageName: 'app.cineark.tv', versionCode, certificateSha256: 'a'.repeat(64) }
    writeFileSync(join(cwd, 'dist/tv.json'), JSON.stringify(manifest))
    writeFileSync(join(cwd, 'dist/tv.md'), 'download ' + versionCode)
    const args = [build, 'tv', 'tv-v1.0.' + versionCode]
    if (previous) args.push(previous)
    return execFileSync(process.execPath, args, opts).trim()
  }
  const first = make(12)
  git('update-ref', ref, first)
  assert.deepEqual(git('ls-tree', '-r', '--name-only', first).split(/\r?\n/),
    ['downloads/tv.md', 'updates/tv.highest.json', 'updates/tv.json'])
  assert.equal(git('ls-files'), 'unrelated')
  const next = make(14, first)
  const late = make(13, first)
  assert.equal(git('rev-parse', next + '^'), first)
  git('update-ref', ref, next, first)
  assert.notEqual(spawnSync('git', ['update-ref', ref, late, first], opts).status, 0)
  assert.equal(git('show', ref + ':downloads/tv.md'), 'download 14')
  assert.equal(git('show', ref + ':updates/tv.highest.json'), git('show', ref + ':updates/tv.json'))

  git('read-tree', next)
  git('restore', '--staged', '--source=' + first, '--', 'downloads/tv.md', 'updates/tv.json')
  const rollback = git('commit-tree', git('write-tree'), '-p', next, '-m', 'Withdraw 14')
  git('update-ref', ref, rollback, next)
  assert.equal(git('show', ref + ':downloads/tv.md'), 'download 12')
  assert.equal(JSON.parse(git('show', ref + ':updates/tv.json')).versionCode, 12)
  const highest = JSON.parse(git('show', ref + ':updates/tv.highest.json'))
  assert.equal(highest.versionCode, 14)
  assert.throws(() => validateVersion('tv', highest.packageName, 14, highest))
  validateVersion('tv', highest.packageName, 15, highest)
})

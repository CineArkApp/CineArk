import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { existsSync, mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import test from 'node:test'
import { fileURLToPath } from 'node:url'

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
  const pubFile = join(cwd, 'published.json')
  writeFileSync(pubFile, JSON.stringify(valid))
  const ok = spawnSync(process.execPath, [script, 'tv', 'tv-v0.1.11', '--verify-release', pubFile], {
    cwd, encoding: 'utf8',
  })
  assert.equal(ok.status, 0, ok.stderr)

  for (const bad of [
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
    assets: [
      { name: 'CineArk-v0.1.12-beta.1-mobile-aarch64.apk', size: 2 },
      { name: 'CineArk-v0.1.12-beta.1-mobile-armv7.apk', size: 2 },
      { name: 'SHA256SUMS.txt', size: 1 },
    ],
  }))
  const preOk = spawnSync(process.execPath, [script, 'mobile', 'mobile-v0.1.12-beta.1', '--verify-release', prePub], {
    cwd: preDist, encoding: 'utf8',
  })
  assert.equal(preOk.status, 0, preOk.stderr)
})

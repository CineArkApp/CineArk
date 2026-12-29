import { verifySigner, validateVersion } from './release-policy.mjs'
import {
  flattenPaginatedPages,
  selectArtifactsToDelete,
  selectArtifactsToSweep,
  selectReleasesToDelete,
  selectReleasesToSweep,
} from './retention-policy.mjs'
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
  assert.equal(verifySigner(output, 'SHA256: ' + pin.match(/../g).join(':').toUpperCase()), pin)
  assert.equal(verifySigner(output, 'SHA-256: ' + pin), pin)
  assert.equal(verifySigner(output, 'sha256:' + pin), pin)
  assert.equal(verifySigner(output, 'Signer #1 certificate SHA-256 digest: ' + pin), pin)
  assert.equal(verifySigner(output, '0x' + pin.toUpperCase()), pin)
  assert.equal(
    verifySigner(output, 'Certificate fingerprints:\n  SHA1: 11:22\n  SHA256: ' + pin.match(/../g).join(':').toUpperCase()),
    pin,
  )
  assert.equal(verifySigner(output, '"' + pin + '"'), pin)
  assert.equal(verifySigner(output, pin, previous), pin)
  for (const invalid of [undefined, '', 'abcd', 'a'.repeat(40), 'zz' + 'a'.repeat(62), other]) {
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

test('release retention keeps only the latest release per channel and isolates drafts/other channels', () => {
  const releases = [
    { id: 10, tag_name: 'tv-v0.1.12', draft: false, prerelease: false },
    { id: 9, tag_name: 'tv-v0.1.12-beta.2', draft: false, prerelease: true },
    { id: 8, tag_name: 'tv-v0.1.11', draft: false, prerelease: false },
    { id: 7, tag_name: 'tv-v0.1.13', draft: true, prerelease: false },
    { id: 6, tag_name: 'mobile-v0.1.11', draft: false, prerelease: false },
    { id: 5, tag_name: 'mobile-v0.1.12-beta.1', draft: false, prerelease: true },
    { id: 4, tag_name: 'v0.1.10', draft: false, prerelease: false },
  ]

  const stableResult = selectReleasesToDelete(releases, {
    channel: 'tv',
    currentTag: 'tv-v0.1.12',
    isPrerelease: false,
  })
  assert.equal(stableResult.keep.id, 10)
  assert.deepEqual(stableResult.remove.map(r => r.tag_name), ['tv-v0.1.12-beta.2', 'tv-v0.1.11'])

  const prereleaseSet = [
    { id: 20, tag_name: 'tv-v0.1.13-beta.2', draft: false, prerelease: true },
    { id: 19, tag_name: 'tv-v0.1.13-beta.1', draft: false, prerelease: true },
    { id: 10, tag_name: 'tv-v0.1.12', draft: false, prerelease: false },
    { id: 5, tag_name: 'mobile-v0.1.12-beta.1', draft: false, prerelease: true },
  ]
  const preResult = selectReleasesToDelete(prereleaseSet, {
    channel: 'tv',
    currentTag: 'tv-v0.1.13-beta.2',
    isPrerelease: true,
  })
  assert.equal(preResult.keep.id, 20)
  assert.deepEqual(preResult.remove.map(r => r.tag_name), ['tv-v0.1.13-beta.1'])

  assert.throws(() => selectReleasesToDelete(releases, {
    channel: 'tv',
    currentTag: 'tv-v0.1.99',
    isPrerelease: false,
  }))
  assert.throws(() => selectReleasesToDelete(releases, {
    channel: 'mobile',
    currentTag: 'tv-v0.1.12',
    isPrerelease: false,
  }))
  assert.throws(() => selectReleasesToDelete(releases, {
    channel: 'tv',
    currentTag: 'tv-v0.1.12',
    isPrerelease: true,
  }))
})

test('artifact retention keeps current artifact across non-monotonic IDs and ignores newer or other-client artifacts', () => {
  const paginated = flattenPaginatedPages([
    {
      total_count: 5,
      artifacts: [
        // Newer artifact has smaller numeric ID than an older artifact (real GitHub API behavior).
        { id: 18060153411, name: 'CineArk-tv-debug-apk', expired: false, created_at: '2026-12-28T15:10:26Z' },
        { id: 18062070198, name: 'CineArk-tv-debug-apk', expired: false, created_at: '2026-12-28T15:00:47Z' },
        { id: 18069999999, name: 'CineArk-tv-debug-apk', expired: false, created_at: '2026-12-28T15:20:00Z' },
      ],
    },
    {
      total_count: 5,
      artifacts: [
        { id: 18057156265, name: 'CineArk-tv-debug-apk', expired: false, created_at: '2026-12-28T14:10:48Z' },
        { id: 18050000000, name: 'CineArk-tv-debug-apk', expired: true, created_at: '2026-12-20T14:10:48Z' },
        { id: 18060828597, name: 'CineArk-mobile-debug-apk', expired: false, created_at: '2026-12-28T15:10:25Z' },
      ],
    },
  ], 'artifacts')

  const result = selectArtifactsToDelete(paginated, {
    name: 'CineArk-tv-debug-apk',
    keepId: '18060153411',
  })
  assert.equal(result.keep.id, 18060153411)
  assert.deepEqual(result.remove.map(a => a.id), [18062070198, 18057156265])

  // Fallback keepArtifact handles brief eventual consistency before the new artifact appears in list pages.
  const fallback = selectArtifactsToDelete(
    [{ id: 100, name: 'CineArk-mobile-debug-apk', expired: false, created_at: '2026-12-28T14:00:00Z' }],
    {
      name: 'CineArk-mobile-debug-apk',
      keepId: '101',
      keepArtifact: { id: 101, name: 'CineArk-mobile-debug-apk', expired: false, created_at: '2026-12-28T15:00:00Z' },
    },
  )
  assert.equal(fallback.keep.id, 101)
  assert.deepEqual(fallback.remove.map(a => a.id), [100])

  assert.throws(() => selectArtifactsToDelete(paginated, { name: 'CineArk-tv-debug-apk', keepId: '999999' }))
  assert.throws(() => selectArtifactsToDelete(paginated, { name: 'CineArk-tv-debug-apk', keepId: '18050000000' }))
  assert.throws(() => selectArtifactsToDelete(paginated, { name: 'CineArk-mobile-debug-apk', keepId: '18060153411' }))
})

test('sweep retention handles legacy-only, partial split, and full split releases safely', () => {
  // 1) Legacy-only: keeps highest semver (v0.1.10 > v0.1.9) and skips drafts/unrelated tags.
  const legacyOnly = selectReleasesToSweep([
    { id: 1, tag_name: 'v0.1.9', draft: false, prerelease: false, created_at: '2026-12-25T00:00:00Z' },
    { id: 2, tag_name: 'v0.1.10', draft: false, prerelease: false, created_at: '2026-12-27T00:00:00Z' },
    { id: 3, tag_name: 'v0.1.0', draft: false, prerelease: false, created_at: '2026-12-20T00:00:00Z' },
    { id: 4, tag_name: 'v0.1.11', draft: true, prerelease: false, created_at: '2026-12-28T00:00:00Z' },
    { id: 5, tag_name: 'custom-archive', draft: false, prerelease: false, created_at: '2026-12-20T00:00:00Z' },
  ])
  assert.deepEqual(legacyOnly.keep.map(r => r.tag_name), ['v0.1.10'])
  assert.deepEqual(legacyOnly.remove.map(r => r.tag_name), ['v0.1.9', 'v0.1.0'])

  // 2) Partial split (only TV published): keeps latest TV + latest legacy so mobile is not orphaned.
  const partialSplit = selectReleasesToSweep([
    { id: 11, tag_name: 'tv-v0.1.11', draft: false, prerelease: false, created_at: '2026-12-29T00:00:00Z' },
    { id: 10, tag_name: 'tv-v0.1.11-beta.1', draft: false, prerelease: true, created_at: '2026-12-28T00:00:00Z' },
    { id: 2, tag_name: 'v0.1.10', draft: false, prerelease: false, created_at: '2026-12-27T00:00:00Z' },
    { id: 1, tag_name: 'v0.1.9', draft: false, prerelease: false, created_at: '2026-12-25T00:00:00Z' },
  ])
  assert.deepEqual(partialSplit.keep.map(r => r.tag_name), ['tv-v0.1.11', 'v0.1.10'])
  assert.deepEqual(partialSplit.remove.map(r => r.tag_name), ['tv-v0.1.11-beta.1', 'v0.1.9'])

  // 3) Full split (both TV and mobile published): keeps latest TV + latest mobile and drops legacy + older releases.
  const fullSplit = selectReleasesToSweep([
    { id: 22, tag_name: 'tv-v0.1.12', draft: false, prerelease: false, created_at: '2026-12-30T00:00:00Z' },
    { id: 21, tag_name: 'tv-v0.1.11', draft: false, prerelease: false, created_at: '2026-12-29T00:00:00Z' },
    { id: 32, tag_name: 'mobile-v0.1.12', draft: false, prerelease: false, created_at: '2026-12-30T00:00:00Z' },
    { id: 31, tag_name: 'mobile-v0.1.11', draft: false, prerelease: false, created_at: '2026-12-29T00:00:00Z' },
    { id: 2, tag_name: 'v0.1.10', draft: false, prerelease: false, created_at: '2026-12-27T00:00:00Z' },
  ])
  assert.deepEqual(fullSplit.keep.map(r => r.tag_name), ['tv-v0.1.12', 'mobile-v0.1.12'])
  assert.deepEqual(fullSplit.remove.map(r => r.tag_name), ['tv-v0.1.11', 'mobile-v0.1.11', 'v0.1.10'])
})

test('sweep artifact retention keeps latest 1 per current name and deletes older and legacy artifacts', () => {
  const result = selectArtifactsToSweep([
    { id: 18060153411, name: 'CineArk-tv-debug-apk', expired: false, created_at: '2026-12-28T15:10:26Z' },
    { id: 18062070198, name: 'CineArk-tv-debug-apk', expired: false, created_at: '2026-12-28T15:00:47Z' },
    { id: 18060828597, name: 'CineArk-mobile-debug-apk', expired: false, created_at: '2026-12-28T15:10:25Z' },
    { id: 17953451366, name: 'CineArk-debug-apk', expired: false, created_at: '2026-12-27T03:50:26Z' },
    { id: 17953250659, name: 'device-test-reports-Tv', expired: false, created_at: '2026-12-27T03:46:17Z' },
    { id: 17000000000, name: 'CineArk-tv-debug-apk', expired: true, created_at: '2026-12-01T00:00:00Z' },
  ])
  assert.deepEqual(result.keep.map(a => a.id), [18060828597, 18060153411])
  assert.deepEqual(result.remove.map(a => a.id), [17953451366, 18062070198, 17953250659])
})

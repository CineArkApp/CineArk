import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { readFileSync, statSync } from 'node:fs'
import { join } from 'node:path'

export function validateVersion(channel, packageName, versionCode, previous) {
  assert(Number.isSafeInteger(versionCode) && versionCode > 0 && versionCode <= 2100000000, 'Invalid versionCode')
  if (previous === undefined) return
  assert.equal(previous.channel, channel)
  assert.equal(previous.packageName, packageName)
  assert(Number.isSafeInteger(previous.versionCode) && previous.versionCode > 0 &&
    versionCode > previous.versionCode, 'versionCode must exceed the highest published stable code')
}

export function normalizeCertSha256(configured) {
  if (typeof configured !== 'string') return ''
  let text = configured.trim().replace(/^["']+|["']+$/g, '').trim()
  if (/[\r\n]/.test(text)) {
    const sha256Line = text
      .split(/\r?\n/)
      .map(line => line.trim())
      .find(line => /sha-?256/i.test(line))
    if (sha256Line) text = sha256Line
  }
  return text
    .replace(/^Signer\s*#\d+\s+certificate\s+SHA-?256\s+digest\s*:\s*/i, '')
    .replace(/^(?:certificate\s+)?sha-?256(?:\s+(?:digest|fingerprint))?\s*[:=]?\s*/i, '')
    .replace(/^0x/i, '')
    .replace(/[\s:-]+/g, '')
    .toLowerCase()
}

export function verifySigner(output, configured, previous) {
  const pin = normalizeCertSha256(configured)
  assert(
    /^[a-f0-9]{64}$/.test(pin),
    `RELEASE_CERT_SHA256 must be a 64-character SHA-256 fingerprint (got length ${pin.length} after normalization)`,
  )
  const matches = [...output.matchAll(/^Signer #([0-9]+) certificate SHA-256 digest: ([a-f0-9]{64})\r?$/gmi)]
  assert(matches.length === 1 && matches[0][1] === '1', 'Expected one verified signer')
  assert(!/^Signer #1 certificate DN: .*CN=Android Debug\b/im.test(output), 'Debug certificate rejected')
  const actual = matches[0][2].toLowerCase()
  assert.equal(actual, pin, `Unexpected release signer (APK SHA-256: ${actual})`)
  if (previous !== undefined) assert.equal(previous.certificateSha256, pin, 'Stable signing certificate changed')
  return pin
}

export const releaseAbis = ['arm64-v8a', 'armeabi-v7a']

export function apkName(channel, version, abi) {
  assert(releaseAbis.includes(abi))
  const suffix = channel === 'tv' ? abi : (abi === releaseAbis[0] ? 'aarch64' : 'armv7')
  return 'CineArk-v' + version + '-' + channel + '-' + suffix + '.apk'
}

export function verifyRelease(channel, tag, published, dir) {
  assert.equal(published.tagName, tag)
  assert.equal(published.isDraft, false, 'Release must not be a draft')
  assert(tag.startsWith(channel + '-v'))
  const version = tag.slice(channel.length + 2)
  assert.match(version, /^\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?$/)
  const isPrerelease = version.includes('-')
  assert.equal(published.isPrerelease, isPrerelease, 'Prerelease flag must match tag')
  const expected = releaseAbis.map(abi => apkName(channel, version, abi))
  expected.push('SHA256SUMS.txt')
  if (!isPrerelease) expected.push(channel + '.json')
  assert(Array.isArray(published.assets))
  assert.equal(published.assets.length, expected.length, 'Published asset count mismatch')
  const actual = new Map(published.assets.map(a => [a.name, a]))
  for (const name of expected) {
    const asset = actual.get(name)
    const file = join(dir, name)
    assert(asset && asset.state === 'uploaded', 'Missing or incomplete upload: ' + name)
    assert.equal(asset.size, statSync(file).size, 'Size mismatch: ' + name)
    const hash = createHash('sha256').update(readFileSync(file)).digest('hex')
    assert.equal(asset.digest, 'sha256:' + hash, 'Missing or incorrect published digest: ' + name)
  }
}

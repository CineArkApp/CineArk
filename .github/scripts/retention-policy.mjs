import assert from 'node:assert/strict'

const channels = ['tv', 'mobile']
const legacyTagPattern = /^v(\d+)\.(\d+)\.(\d+)(?:-[0-9A-Za-z.-]+)?$/

export const currentArtifactNames = [
  'CineArk-tv-debug-apk',
  'CineArk-mobile-debug-apk',
  'unit-test-reports-tv',
  'unit-test-reports-mobile',
  'device-test-reports-tv',
  'device-test-reports-mobile',
  'cineark-spdif-jniLibs',
]

export function channelTagPattern(channel) {
  assert(channels.includes(channel), 'Unsupported channel: ' + channel)
  return new RegExp('^' + channel + '-v(\\d+)\\.(\\d+)\\.(\\d+)(?:-[0-9A-Za-z.-]+)?$')
}

function parseVersionTuple(tag, pattern) {
  const m = typeof tag === 'string' ? tag.match(pattern) : null
  if (!m) return null
  return [Number(m[1]), Number(m[2]), Number(m[3])]
}

function compareReleasesDesc(a, b, pattern) {
  const va = parseVersionTuple(a.tag_name, pattern)
  const vb = parseVersionTuple(b.tag_name, pattern)
  if (va && vb) {
    for (let i = 0; i < 3; i += 1) {
      if (va[i] !== vb[i]) return vb[i] - va[i]
    }
  }
  const ta = Date.parse(a.published_at || a.created_at || '') || 0
  const tb = Date.parse(b.published_at || b.created_at || '') || 0
  if (ta !== tb) return tb - ta
  return (b.id || 0) - (a.id || 0)
}

export function flattenPaginatedPages(parsed, field) {
  if (field) {
    if (Array.isArray(parsed)) {
      const items = []
      for (const page of parsed) {
        if (page && Array.isArray(page[field])) items.push(...page[field])
      }
      return items
    }
    if (parsed && Array.isArray(parsed[field])) return parsed[field]
    return []
  }
  if (!Array.isArray(parsed)) return []
  return parsed.some(Array.isArray) ? parsed.flat(1) : parsed
}

export function selectReleasesToDelete(releases, { channel, currentTag, isPrerelease = false }) {
  const tagPattern = channelTagPattern(channel)
  assert(typeof currentTag === 'string' && tagPattern.test(currentTag), 'Invalid release tag: ' + currentTag)
  const version = currentTag.slice(channel.length + 2)
  assert.equal(version.includes('-'), Boolean(isPrerelease), 'Prerelease flag must match tag')
  assert(Array.isArray(releases), 'releases must be an array')

  const current = releases.find(r => r && !r.draft && r.tag_name === currentTag)
  assert(current && Number.isSafeInteger(current.id), 'Current published release not found: ' + currentTag)
  assert.equal(Boolean(current.prerelease), Boolean(isPrerelease), 'Current release prerelease state mismatch')

  const remove = releases.filter(r => {
    if (!r || r.draft || !Number.isSafeInteger(r.id)) return false
    if (r.id === current.id || r.tag_name === currentTag) return false
    if (typeof r.tag_name !== 'string' || !tagPattern.test(r.tag_name)) return false
    if (isPrerelease) return Boolean(r.prerelease)
    return true
  })

  return { keep: current, remove }
}

export function selectArtifactsToDelete(artifacts, { name, keepId, keepArtifact }) {
  assert(typeof name === 'string' && name.trim().length > 0, 'Artifact name is required')
  const keepIdStr = String(keepId ?? '').trim()
  assert(/^\d+$/.test(keepIdStr), 'keepId must be a numeric artifact id')
  assert(Array.isArray(artifacts), 'artifacts must be an array')

  const keep = artifacts.find(a => a && String(a.id) === keepIdStr) ?? keepArtifact
  assert(keep && String(keep.id) === keepIdStr, 'Current uploaded artifact not found: ' + keepIdStr)
  assert.equal(keep.name, name, 'Current artifact name mismatch')
  assert.equal(Boolean(keep.expired), false, 'Current artifact is already expired')

  const keepTime = Date.parse(keep.created_at)
  assert(Number.isFinite(keepTime), 'Current artifact missing valid created_at')

  const remove = artifacts.filter(a => {
    if (!a || a.expired || a.name !== name) return false
    if (String(a.id) === keepIdStr) return false
    const time = Date.parse(a.created_at)
    return Number.isFinite(time) && time <= keepTime
  })

  return { keep, remove }
}

export function selectReleasesToSweep(releases) {
  assert(Array.isArray(releases), 'releases must be an array')
  const nonDraft = releases.filter(r => r && !r.draft && Number.isSafeInteger(r.id) && typeof r.tag_name === 'string')

  const tvPattern = channelTagPattern('tv')
  const mobilePattern = channelTagPattern('mobile')
  const managed = []
  const tvAll = []
  const mobileAll = []
  const legacyAll = []

  for (const r of nonDraft) {
    if (tvPattern.test(r.tag_name)) {
      managed.push(r)
      tvAll.push(r)
    } else if (mobilePattern.test(r.tag_name)) {
      managed.push(r)
      mobileAll.push(r)
    } else if (legacyTagPattern.test(r.tag_name)) {
      managed.push(r)
      legacyAll.push(r)
    }
  }

  const keepIds = new Set()
  const pickLatest = (list, pattern) => {
    const stable = list.filter(r => !r.prerelease).sort((a, b) => compareReleasesDesc(a, b, pattern))
    if (stable.length > 0) return { release: stable[0], isStable: true }
    const pre = list.filter(r => r.prerelease).sort((a, b) => compareReleasesDesc(a, b, pattern))
    if (pre.length > 0) return { release: pre[0], isStable: false }
    return null
  }

  const tvPicked = pickLatest(tvAll, tvPattern)
  const mobilePicked = pickLatest(mobileAll, mobilePattern)
  if (tvPicked) keepIds.add(tvPicked.release.id)
  if (mobilePicked) keepIds.add(mobilePicked.release.id)

  // Keep the latest legacy unified release until both TV and mobile have published their own stable releases.
  if (!tvPicked?.isStable || !mobilePicked?.isStable) {
    const legacyPicked = pickLatest(legacyAll, legacyTagPattern)
    if (legacyPicked) keepIds.add(legacyPicked.release.id)
  }

  const keep = managed.filter(r => keepIds.has(r.id))
  const remove = managed.filter(r => !keepIds.has(r.id))
  return { keep, remove }
}

export function selectArtifactsToSweep(artifacts, { currentNames = currentArtifactNames } = {}) {
  assert(Array.isArray(artifacts), 'artifacts must be an array')
  const allowed = new Set(currentNames)
  const byName = new Map()

  for (const a of artifacts) {
    if (!a || a.expired || typeof a.name !== 'string') continue
    if (!byName.has(a.name)) byName.set(a.name, [])
    byName.get(a.name).push(a)
  }

  const keep = []
  const remove = []
  for (const [name, list] of [...byName.entries()].sort((a, b) => a[0].localeCompare(b[0]))) {
    list.sort((a, b) => {
      const ta = Date.parse(a.created_at || '') || 0
      const tb = Date.parse(b.created_at || '') || 0
      if (ta !== tb) return tb - ta
      return Number(b.id || 0) - Number(a.id || 0)
    })
    if (allowed.has(name)) {
      keep.push(list[0])
      remove.push(...list.slice(1))
    } else {
      remove.push(...list)
    }
  }

  return { keep, remove }
}

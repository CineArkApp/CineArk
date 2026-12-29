// Prunes older GitHub Releases (per client channel) or older Actions Artifacts (per artifact name),
// or sweeps the entire repository backlog to keep only the latest versions.
// Usage:
//   node .github/scripts/prune-packages.mjs releases <tv|mobile> <tag> [--prerelease] [--dry-run] [--repo owner/repo]
//   node .github/scripts/prune-packages.mjs artifacts <artifact-name> <keep-artifact-id> [--dry-run] [--repo owner/repo]
//   node .github/scripts/prune-packages.mjs sweep [--no-releases] [--no-artifacts] [--dry-run] [--repo owner/repo]
import {
  flattenPaginatedPages,
  selectArtifactsToDelete,
  selectArtifactsToSweep,
  selectReleasesToDelete,
  selectReleasesToSweep,
} from './retention-policy.mjs'
import assert from 'node:assert/strict'
import { execFile, execFileSync } from 'node:child_process'
import { appendFileSync } from 'node:fs'
import { promisify } from 'node:util'

const execFileAsync = promisify(execFile)

const rawArgs = process.argv.slice(2)
const positional = []
let dryRun = false
let isPrerelease = false
let cleanReleases = true
let cleanArtifacts = true
let repo = process.env.GITHUB_REPOSITORY || ''

for (let i = 0; i < rawArgs.length; i += 1) {
  const arg = rawArgs[i]
  if (arg === '--dry-run') {
    dryRun = true
  } else if (arg === '--prerelease') {
    isPrerelease = true
  } else if (arg === '--no-releases') {
    cleanReleases = false
  } else if (arg === '--no-artifacts') {
    cleanArtifacts = false
  } else if (arg === '--repo') {
    repo = rawArgs[++i] || ''
  } else if (arg.startsWith('--')) {
    throw new Error('Unknown option: ' + arg)
  } else {
    positional.push(arg)
  }
}

assert(/^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(repo), 'Valid GITHUB_REPOSITORY or --repo owner/repo is required')

function quoteForCmd(args) {
  return 'gh.cmd ' + args.map(arg => '"' + String(arg).replace(/"/g, '\\"') + '"').join(' ')
}

function runGh(args) {
  const opts = {
    encoding: 'utf8',
    maxBuffer: 32 << 20,
    stdio: ['ignore', 'pipe', 'pipe'],
  }
  try {
    return execFileSync('gh', args, opts)
  } catch (err) {
    if (process.platform === 'win32' && err.code === 'ENOENT') {
      return execFileSync(process.env.ComSpec || 'cmd.exe', ['/d', '/s', '/c', quoteForCmd(args)], {
        ...opts,
        windowsVerbatimArguments: true,
      })
    }
    throw err
  }
}

async function runGhAsync(args) {
  const opts = { encoding: 'utf8', maxBuffer: 8 << 20 }
  try {
    return (await execFileAsync('gh', args, opts)).stdout
  } catch (err) {
    if (process.platform === 'win32' && err.code === 'ENOENT') {
      return (await execFileAsync(process.env.ComSpec || 'cmd.exe', ['/d', '/s', '/c', quoteForCmd(args)], {
        ...opts,
        windowsVerbatimArguments: true,
      })).stdout
    }
    throw err
  }
}

function ghApi(args, { ignoreNotFound = false } = {}) {
  try {
    return runGh(['api', ...args])
  } catch (err) {
    const stderr = String(err.stderr || '')
    if (ignoreNotFound && /\b404\b/.test(stderr)) {
      return null
    }
    throw new Error(`gh api ${args.join(' ')} failed: ${stderr.trim() || err.message}`)
  }
}

async function ghDelete(endpoint) {
  try {
    await runGhAsync(['api', '-X', 'DELETE', endpoint])
    return 'deleted'
  } catch (err) {
    const stderr = String(err.stderr || '')
    if (/\b404\b/.test(stderr)) return 'already-deleted'
    throw new Error(`DELETE ${endpoint} failed: ${stderr.trim() || err.message}`)
  }
}

async function runPool(items, concurrency, worker) {
  let index = 0
  const runners = Array.from({ length: Math.min(concurrency, items.length) }, async () => {
    while (index < items.length) {
      const current = index++
      await worker(items[current])
    }
  })
  await Promise.all(runners)
}

function appendSummary(lines) {
  const summaryPath = process.env.GITHUB_STEP_SUMMARY
  if (summaryPath) {
    appendFileSync(summaryPath, lines.join('\n') + '\n', 'utf8')
  }
}

const [mode, target, current] = positional
assert(['releases', 'artifacts', 'sweep'].includes(mode), 'Mode must be "releases", "artifacts", or "sweep"')

if (mode === 'releases') {
  const channel = target
  const currentTag = current
  const raw = ghApi(['--paginate', '--slurp', '-X', 'GET', '-F', 'per_page=100', `repos/${repo}/releases`])
  const releases = flattenPaginatedPages(JSON.parse(raw || '[]'))
  const { keep, remove } = selectReleasesToDelete(releases, { channel, currentTag, isPrerelease })

  console.log(`Keeping ${channel} release ${keep.tag_name} (id=${keep.id})`)
  for (const r of remove) {
    if (dryRun) {
      console.log(`[dry-run] Would delete ${channel} release ${r.tag_name} (id=${r.id})`)
    } else {
      const status = await ghDelete(`repos/${repo}/releases/${r.id}`)
      console.log(`${status === 'already-deleted' ? 'Already deleted' : 'Deleted'} ${channel} release ${r.tag_name} (id=${r.id})`)
    }
  }
  console.log(`Pruned ${remove.length} older ${channel} release(s)${dryRun ? ' (dry-run)' : ''}`)
} else if (mode === 'artifacts') {
  const name = target
  const keepId = current
  const raw = ghApi([
    '--paginate',
    '--slurp',
    '-X',
    'GET',
    '-F',
    'per_page=100',
    '-f',
    `name=${name}`,
    `repos/${repo}/actions/artifacts`,
  ])
  const artifacts = flattenPaginatedPages(JSON.parse(raw || '[]'), 'artifacts')
  let keepArtifact
  if (!artifacts.some(a => a && String(a.id) === String(keepId))) {
    const singleRaw = ghApi([`repos/${repo}/actions/artifacts/${keepId}`], { ignoreNotFound: true })
    if (singleRaw) keepArtifact = JSON.parse(singleRaw)
  }
  const { keep, remove } = selectArtifactsToDelete(artifacts, { name, keepId, keepArtifact })

  console.log(`Keeping artifact ${keep.name} (id=${keep.id}, created_at=${keep.created_at})`)
  for (const a of remove) {
    if (dryRun) {
      console.log(`[dry-run] Would delete artifact ${a.name} (id=${a.id}, created_at=${a.created_at})`)
    } else {
      const status = await ghDelete(`repos/${repo}/actions/artifacts/${a.id}`)
      console.log(`${status === 'already-deleted' ? 'Already deleted' : 'Deleted'} artifact ${a.name} (id=${a.id}, created_at=${a.created_at})`)
    }
  }
  console.log(`Pruned ${remove.length} older "${name}" artifact(s)${dryRun ? ' (dry-run)' : ''}`)
} else {
  const summaryLines = [`## Prune older packages${dryRun ? ' (dry-run)' : ''}`, '']
  if (!cleanReleases && !cleanArtifacts) {
    console.log('Nothing selected to prune.')
    summaryLines.push('No cleanup targets were enabled.')
    appendSummary(summaryLines)
    process.exit(0)
  }

  if (cleanReleases) {
    const raw = ghApi(['--paginate', '--slurp', '-X', 'GET', '-F', 'per_page=100', `repos/${repo}/releases`])
    const releases = flattenPaginatedPages(JSON.parse(raw || '[]'))
    const { keep, remove } = selectReleasesToSweep(releases)

    console.log(`=== Releases: keep ${keep.length}, ${dryRun ? 'would delete' : 'delete'} ${remove.length} ===`)
    for (const r of keep) {
      console.log(`  KEEP   release ${r.tag_name} (id=${r.id})`)
    }
    if (dryRun) {
      for (const r of remove) {
        console.log(`  [dry-run] DELETE release ${r.tag_name} (id=${r.id})`)
      }
    } else {
      await runPool(remove, 4, async r => {
        const status = await ghDelete(`repos/${repo}/releases/${r.id}`)
        console.log(`  ${status === 'already-deleted' ? 'ALREADY' : 'DELETED'} release ${r.tag_name} (id=${r.id})`)
      })
    }

    summaryLines.push(
      `### Releases`,
      `- Kept (${keep.length}): ${keep.length ? keep.map(r => '`' + r.tag_name + '`').join(', ') : 'none'}`,
      `- ${dryRun ? 'Would delete' : 'Deleted'}: **${remove.length}**`,
      '',
    )
  }

  if (cleanArtifacts) {
    const raw = ghApi(['--paginate', '--slurp', '-X', 'GET', '-F', 'per_page=100', `repos/${repo}/actions/artifacts`])
    const artifacts = flattenPaginatedPages(JSON.parse(raw || '[]'), 'artifacts')
    const { keep, remove } = selectArtifactsToSweep(artifacts)

    console.log(`=== Artifacts: keep ${keep.length}, ${dryRun ? 'would delete' : 'delete'} ${remove.length} ===`)
    for (const a of keep) {
      console.log(`  KEEP   artifact ${a.name} (id=${a.id}, created_at=${a.created_at})`)
    }
    if (dryRun) {
      const counts = new Map()
      for (const a of remove) counts.set(a.name, (counts.get(a.name) || 0) + 1)
      for (const [name, count] of [...counts.entries()].sort((a, b) => a[0].localeCompare(b[0]))) {
        console.log(`  [dry-run] DELETE ${count}x ${name}`)
      }
    } else {
      let done = 0
      await runPool(remove, 5, async a => {
        const status = await ghDelete(`repos/${repo}/actions/artifacts/${a.id}`)
        done += 1
        if (done <= 5 || done === remove.length || done % 20 === 0) {
          console.log(`  [${done}/${remove.length}] ${status === 'already-deleted' ? 'ALREADY' : 'DELETED'} artifact ${a.name} (id=${a.id})`)
        }
      })
    }

    summaryLines.push(
      `### Actions Artifacts`,
      `- Kept (${keep.length}): ${keep.length ? keep.map(a => '`' + a.name + '`').join(', ') : 'none'}`,
      `- ${dryRun ? 'Would delete' : 'Deleted'}: **${remove.length}**`,
      '',
    )
  }

  appendSummary(summaryLines)
}

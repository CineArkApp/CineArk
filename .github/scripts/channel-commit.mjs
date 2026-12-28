// Build the complete channel tree locally. Only the workflow can publish the commit.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { join } from 'node:path'

const [channel, tag, previous] = process.argv.slice(2)
assert(channel === 'tv' || channel === 'mobile')
assert(tag.startsWith(channel + '-v') && /^\d+\.\d+\.\d+$/.test(tag.slice(channel.length + 2)))
assert(!previous || /^[0-9a-f]{40}$/.test(previous))
const env = { ...process.env, GIT_INDEX_FILE: join(process.env.RUNNER_TEMP, channel + '.index') }
const git = (...args) => execFileSync('git', args, { env, encoding: 'utf8' }).trim()

git('read-tree', previous || '--empty')
const manifest = git('hash-object', '-w', 'dist/' + channel + '.json')
const page = git('hash-object', '-w', 'dist/' + channel + '.md')
function add(blob, path) {
  git('update-index', '--add', '--cacheinfo', '100644,' + blob + ',' + path)
}
// On rollback restore only the live manifest and page. Preserve the highest code and certificate.
add(manifest, 'updates/' + channel + '.highest.json')
add(manifest, 'updates/' + channel + '.json')
add(page, 'downloads/' + channel + '.md')
const parent = previous ? ['-p', previous] : []
console.log(git('commit-tree', git('write-tree'), ...parent, '-m', 'Update ' + tag))

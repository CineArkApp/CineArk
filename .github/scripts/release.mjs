// Run from the repository root. --check inspects local unsigned builds without staging them.
import { apkName, releaseAbis, validateVersion, verifySigner, verifyRelease } from './release-policy.mjs'
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { copyFileSync, existsSync, mkdirSync, readFileSync, statSync, writeFileSync } from 'node:fs'
import { basename, join } from 'node:path'

const [channel, tag, mode, arg4] = process.argv.slice(2)
assert(['tv', 'mobile'].includes(channel))
assert(['--check', '--stage', '--verify-release'].includes(mode))
const tv = channel === 'tv'
const packageName = tv ? 'app.cineark.tv' : 'app.cineark.app'

if (mode === '--verify-release') {
  assert(arg4, 'Expected path to release API JSON')
  const published = JSON.parse(readFileSync(arg4, 'utf8'))
  verifyRelease(channel, tag, published, 'dist')
  process.exit(0)
}

const previous = arg4 ? JSON.parse(readFileSync(arg4, 'utf8')) : undefined
const release = 'app-' + channel + '/build/outputs/apk/release'
const metadata = JSON.parse(readFileSync(join(release, 'output-metadata.json')))
assert.equal(metadata.applicationId, packageName)
assert.equal(metadata.variantName, 'release')
assert.equal(metadata.elements.length, 2)
const { versionCode, versionName } = metadata.elements[0]
assert.equal(channel + '-v' + versionName, tag)
assert.match(versionName, /^\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?$/)
validateVersion(channel, packageName, versionCode, previous)

function resolveSdkRoot() {
  const envSdk = process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT
  if (envSdk) return envSdk
  if (existsSync('local.properties')) {
    const line = readFileSync('local.properties', 'utf8').split(/\r?\n/).find(l => l.trim().startsWith('sdk.dir='))
    if (line) return line.slice(line.indexOf('=') + 1).trim().replace(/\\([:\\])/g, '$1')
  }
  throw new Error('ANDROID_HOME or ANDROID_SDK_ROOT is required')
}

const tools = join(resolveSdkRoot(), 'build-tools', '35.0.0')
const aaptBin = join(tools, process.platform === 'win32' ? 'aapt.exe' : 'aapt')
const aapt = (...args) => execFileSync(aaptBin, args, { encoding: 'utf8', maxBuffer: 16 << 20 })
const assets = {}
const packages = []
let certificate
for (const abi of releaseAbis) {
  const matches = metadata.elements.filter(e => e.filters.length === 1 &&
    e.filters[0].filterType === 'ABI' && e.filters[0].value === abi)
  assert.equal(matches.length, 1, abi)
  const [e] = matches
  assert.equal(e.versionName, versionName)
  assert.equal(e.versionCode, versionCode)
  assert.equal(basename(e.outputFile), e.outputFile)
  const apk = join(release, e.outputFile)
  const info = aapt('dump', 'badging', apk)
  assert(info.startsWith("package: name='" + packageName + "' versionCode='" + versionCode +
    "' versionName='" + versionName + "'"))
  assert(info.includes("launchable-activity: name='app.cineark.tv.app.MainActivity'"), 'Missing launcher activity')
  assert.equal(info.includes('leanback-launchable-activity:'), tv)
  assert.equal(/\bapplication:[^\r\n]*\bbanner='[^']+'/.test(info), tv, 'Unexpected TV banner state')
  assert.equal(info.includes("uses-feature-not-required: name='android.hardware.touchscreen'"), tv)
  assert.equal(info.includes("uses-feature: name='android.hardware.touchscreen'"), !tv)
  assert.equal(info.includes("name='android.software.leanback'"), tv)
  assert.equal(info.match(/^native-code:.*$/m)?.[0].trim(), "native-code: '" + abi + "'")
  const xml = aapt('dump', 'xmltree', apk, 'AndroidManifest.xml')
  for (const required of ['android.permission.ACCESS_NETWORK_STATE', packageName + '.provider',
    packageName + '.androidx-startup', 'cineark-' + channel, 'cineark']) {
    assert(xml.includes('="' + required + '"'), required)
  }
  assert.equal(xml.split('="app.cineark.tv.feature.server.discovery.ServerDiscoveryInitializer"').length, 2)
  assert(!xml.includes(tv ? '="cineark-mobile"' : '="cineark-tv"'))
  const entries = aapt('list', apk).split(/\r?\n/)
  for (const lib of ['libass.so', 'libasskt.so', 'libdovi_android.so', 'libffmpegJNI.so']) {
    assert(entries.includes('lib/' + abi + '/' + lib), lib)
  }
  assert.deepEqual(entries.filter(p => p.endsWith('/libcineark_spdif.so')),
    tv ? ['lib/' + abi + '/libcineark_spdif.so'] : [])

  if (mode === '--stage') {
    assert(!apk.endsWith('-unsigned.apk'))
    const output = execFileSync('java', ['-jar', join(tools, 'lib', 'apksigner.jar'),
      'verify', '--print-certs', apk], { encoding: 'utf8' })
    certificate = verifySigner(output, process.env.RELEASE_CERT_SHA256, previous)
  }
  const file = apkName(channel, versionName, abi)
  const url = 'https://github.com/CineArkApp/CineArk/releases/download/' + tag + '/' + file
  const sha256 = createHash('sha256').update(readFileSync(apk)).digest('hex')
  assets[abi] = { file, url, size: statSync(apk).size, sha256 }
  packages.push([apk, file])
}
const mapping = readFileSync('app-' + channel + '/build/outputs/mapping/release/mapping.txt', 'utf8')
const tvTypes = ['app.cineark.tv.feature.player.audio.SpdifMuxer', 'app.cineark.tv.feature.account.QrLoginServer',
  'app.cineark.tv.feature.player.DisplayRefreshRateController', 'com.google.zxing.qrcode.QRCodeWriter',
  'app.cineark.tv.core.ui.theme.TvFocusKt', 'app.cineark.tv.core.ui.theme.TvButtonsAndCardsKt',
  'app.cineark.tv.core.ui.theme.TvScrollAndBadgesKt', 'app.cineark.tv.feature.settings.TvSettingsStore',
  'app.cineark.tv.feature.account.TvAddAccountLayoutKt', 'app.cineark.tv.feature.account.TvEditProfileKt',
  'app.cineark.tv.feature.home.TvServerLibraryLayoutOverlayKt']
const mobileTypes = ['app.cineark.tv.feature.player.PlayerTouchGestureLayerKt',
  'app.cineark.tv.feature.player.MobilePlayerOsdOverlayKt', 'app.cineark.tv.core.data.backup.MobileBackupFiles',
  'app.cineark.tv.core.ui.theme.ArkSurfaceTokensKt', 'app.cineark.tv.core.ui.theme.ArkMobileControlsKt',
  'app.cineark.tv.core.ui.theme.ArkCardDecorationsKt', 'app.cineark.tv.feature.settings.MobileSettingsStore',
  'app.cineark.tv.feature.player.MobilePipSupportKt', 'app.cineark.tv.feature.home.MobileServerLibraryLayoutKt']
for (const name of tv ? mobileTypes : tvTypes) {
  assert(!mapping.includes('\n' + name + ' -> '), 'Unexpected opposite client class: ' + name)
}
assert(mapping.includes('app.cineark.tv.app.InstalledClient -> app.cineark.tv.app.InstalledClient:'))
if (tv) assert(mapping.includes(tvTypes[0] + ' -> ' + tvTypes[0] + ':'))
const manifest = { schemaVersion: 1, channel, packageName, versionName, versionCode, tag, certificateSha256: certificate, assets }
const json = JSON.stringify(manifest, null, 2) + '\n'
if (mode === '--stage') {
  mkdirSync('dist')
  for (const [apk, file] of packages) copyFileSync(apk, join('dist', file))
  writeFileSync('dist/SHA256SUMS.txt', Object.values(assets).map(a => a.sha256 + '  ' + a.file + '\n').join(''))
  if (!versionName.includes('-')) {
    writeFileSync('dist/' + channel + '.json', json)
    const links = Object.entries(assets).map(([abi, a]) =>
      '- [' + abi + ' (' + a.file + ')](' + a.url + ')  \n  SHA-256 `' + a.sha256 + '`')
    const upgradeGuide = [
      '## 覆盖安装说明',
      '',
      '1. 首次安装请选择对应端的正式包。后续升级请使用同端同签名的新版本，保留原应用数据。',
      '2. 64 位 ARM 设备选择 `arm64-v8a`，32 位 ARM 设备选择 `armeabi-v7a`，安装前请核对上方 SHA-256。',
      '3. 若系统提示签名不匹配，请立即停止安装并核实下载来源，切勿卸载原应用以免丢失账号与播放记录。',
      '4. 升级完成后即可通过本端应用内更新自动检查后续稳定版本。',
    ].join('\n')
    writeFileSync('dist/' + channel + '.md', '# CineArk ' + (tv ? 'TV' : '手机和平板') + ' ' +
      versionName + '\n\n' + packageName + ' · versionCode ' + versionCode + ' · `' + tag + '`\n\n' +
      links.join('\n') + '\n\n' + upgradeGuide + '\n')
  }
}
console.log(json)

// Takes the studio's Kotlin from the app as it is, and writes it to build/app
// for the browser's compiler. The app's files stay the only ones: what a
// browser can't do is changed here, each change named, and one that no longer
// fits stops the build, so the two can't drift apart unseen.
import { mkdirSync, readFileSync, readdirSync, rmSync, statSync, writeFileSync } from 'node:fs'
import { dirname, join, relative } from 'node:path'
import { fileURLToPath } from 'node:url'
import { patches, skip } from './patches.mjs'
import './gen.mjs'

const here = dirname(fileURLToPath(import.meta.url))
const from = join(here, '../../app/src/main/kotlin'), to = join(here, 'build/app')

const files = []
const walk = (d) => { for (const n of readdirSync(d)) { const p = join(d, n); statSync(p).isDirectory() ? walk(p) : n.endsWith('.kt') && files.push(relative(from, p)) } }
walk(from)
const put = (p, s) => { let old; try { old = readFileSync(p, 'utf8') } catch {} if (old !== s) { mkdirSync(dirname(p), { recursive: true }); writeFileSync(p, s) } }

const used = new Set()
const made = new Set([join(to, 'org/paw/app/Engine.kt')])
for (const f of files) {
  const name = f.replace('org/paw/app/', '')
  if (name.startsWith('social/') || skip.includes(name)) continue
  let s = readFileSync(join(from, f), 'utf8')
  for (const p of patches[name] ?? []) {
    const n = typeof p.find === 'string' ? s.split(p.find).length - 1 : [...s.matchAll(p.find)].length
    if (n !== (p.times ?? 1)) throw new Error(`${name}: "${p.why}" fits ${n} times, not ${p.times ?? 1}. The app changed there: look at patches.mjs`)
    s = typeof p.find === 'string' ? s.split(p.find).join(p.put) : s.replace(p.find, p.put)
  }
  used.add(name)
  s = s
    .replace(/Dispatchers\.IO/g, 'Dispatchers.Default')
    .replace('import androidx.compose.ui.platform.LocalContext\n', 'import web.LocalContext\n')
  const add = ['web.*']
  if (/nativeCanvas/.test(s)) add.push('android.graphics.drawText', 'android.graphics.drawLines', 'android.graphics.clipRect')
  s = s.replace(/^(package .*\n)/m, `$1\n${add.map((x) => `import ${x}`).join('\n')}\n`)
  const p = join(to, f)
  made.add(p)
  put(p, s)
}
for (const n of Object.keys(patches)) if (!used.has(n)) throw new Error(`patches.mjs changes ${n}, which isn't there`)
// What went out of the app goes out of the site.
const sweep = (d) => { for (const n of readdirSync(d)) { const p = join(d, n); statSync(p).isDirectory() ? sweep(p) : made.has(p) || rmSync(p) } }

const gradle = readFileSync(join(here, '../../app/build.gradle.kts'), 'utf8')
const version = /versionName\s*=\s*"([^"]+)"/.exec(gradle)?.[1] ?? 'Unknown'
const v = join(to, 'web/Version.kt')
made.add(v)
put(v, `package web\n\n/** The app this was made from. */\nconst val APP_VERSION = "${version}"\n`)
// The word Deivox, from the app's vector drawing.
const xml = readFileSync(join(here, '../../app/src/main/res/drawable/deivox_wordmark.xml'), 'utf8')
const at = (n) => { const m = new RegExp(`android:${n}="([^"]+)"`).exec(xml); if (!m) throw new Error('deivox_wordmark.xml has no ' + n); return m[1] }
if (xml.split('<path').length !== 2) throw new Error('deivox_wordmark.xml has more than one path')
const w = join(to, 'web/Wordmark.kt')
made.add(w)
put(w, `package web

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

val wordmark: ImageVector = ImageVector.Builder("Deivox", ${parseFloat(at('width'))}.dp, ${parseFloat(at('height'))}.dp, ${at('viewportWidth')}f, ${at('viewportHeight')}f)
    .addPath(addPathNodes("${at('pathData')}"), stroke = SolidColor(Color(0xFF${at('strokeColor').slice(1)})), strokeLineWidth = ${at('strokeWidth')}f, strokeLineCap = StrokeCap.${at('strokeLineCap').replace(/^./, (c) => c.toUpperCase())}, strokeLineJoin = StrokeJoin.${at('strokeLineJoin').replace(/^./, (c) => c.toUpperCase())}).build()
`)
sweep(to)
console.log(`${used.size} files from the app, ${version}`)

// The drum kits and the starter sounds of the app, as the site serves them.
// A file on the site may be 25 MB at most, so a bigger one goes in parts.
import { copyFileSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const from = join(here, '../../app/src/main/assets'), to = join(here, 'build/site')
const PART = 20 * 1024 * 1024
const list = []
const walk = (rel) => {
  for (const name of readdirSync(join(from, rel)).sort()) {
    const p = rel ? `${rel}/${name}` : name
    if (p === 'third-party-licenses') continue
    const size = statSync(join(from, p))
    if (size.isDirectory()) { walk(p); continue }
    mkdirSync(dirname(join(to, p)), { recursive: true })
    if (size.size <= PART) { copyFileSync(join(from, p), join(to, p)); list.push([p, size.size]); continue }
    const all = readFileSync(join(from, p))
    const parts = Math.ceil(all.length / PART)
    for (let i = 0; i < parts; i++) writeFileSync(join(to, `${p}.${i}`), all.subarray(i * PART, (i + 1) * PART))
    list.push([p, size.size, parts])
  }
}
walk('')
writeFileSync(join(to, 'assets.json'), JSON.stringify(list))
for (const f of ['engine-host.js', 'store.js', 'm4a.js', 'worklet.js']) copyFileSync(join(here, 'page', f), join(to, f))
copyFileSync(join(here, 'build/engine/slow.json'), join(to, 'slow.json'))
console.log(`${list.length} sounds`)

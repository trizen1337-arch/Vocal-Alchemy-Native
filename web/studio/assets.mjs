// The drum kits and the starter sounds of the app, as the site serves them.
// A file on the site may be 25 MB at most, so a bigger one goes in parts.
// Each lies under a name made from what is in it, a/<print>/<path>: phones keep these files
// and don't ask again, so a changed one must never have the name of the one before it.
import { createHash } from 'node:crypto'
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
    const all = readFileSync(join(from, p)), print = createHash('sha256').update(all).digest('hex').slice(0, 12), at = join(to, 'a', print, p)
    mkdirSync(dirname(at), { recursive: true })
    const parts = all.length <= PART ? 0 : Math.ceil(all.length / PART)
    if (!parts) writeFileSync(at, all)
    for (let i = 0; i < parts; i++) writeFileSync(`${at}.${i}`, all.subarray(i * PART, (i + 1) * PART))
    list.push([p, all.length, parts, print])
  }
}
walk('')
writeFileSync(join(to, 'assets.json'), JSON.stringify(list))
for (const f of ['engine-host.js', 'store.js', 'm4a.js', 'worklet.js']) copyFileSync(join(here, 'page', f), join(to, f))
copyFileSync(join(here, 'build/engine/slow.json'), join(to, 'slow.json'))
console.log(`${list.length} sounds`)

// Puts what was built where the site serves it: the code under a name made from
// what is in it, so a browser never mixes two versions, and the sounds beside it.
import { createHash } from 'node:crypto'
import { copyFileSync, cpSync, existsSync, mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { build } from 'esbuild'

const here = dirname(fileURLToPath(import.meta.url)), site = join(here, 'build/site'), to = join(here, '../public/studio')
const js = join(here, 'build/compileSync/js/main/productionExecutable/kotlin')
// Skia is a script of its own: the code made from Kotlin finds its functions on the page.
for (const f of ['skiko.js', 'skiko.wasm']) copyFileSync(join(here, 'build/skiko', f), join(site, f))
await build({ entryPoints: [join(js, 'studio.mjs')], bundle: true, minify: true, format: 'esm', target: ['safari15.4', 'chrome100'], outfile: join(site, 'studio.js'), external: ['module', 'fs', 'url', 'path'], logLevel: 'warning' })
// Barvis on his own, for the pages around it.
await build({ entryPoints: [join(here, 'ear/build/compileSync/js/main/productionExecutable/kotlin/barvis.mjs')], bundle: true, minify: true, format: 'esm', target: ['safari15.4', 'chrome100'], outfile: join(site, 'barvis.js'), external: ['module', 'fs', 'url', 'path'], logLevel: 'warning' })
copyFileSync(join(site, 'barvis/ear.bin'), join(site, 'ear.bin'))
const res = join(here, '../../app/src/main/res')
for (const f of ['deivox_mark.png', 'deivox_lockup.png']) copyFileSync(join(res, 'drawable-nodpi', f), join(site, f))
copyFileSync(join(res, 'font/onest.ttf'), join(site, 'onest.ttf'))

copyFileSync(join(here, 'fonts/symbols.ttf'), join(site, 'symbols.ttf'))
// Faces for other scripts, as Ubuntu packs them (fonts-noto-core, -cjk, -color-emoji); all under the Open Font License.
const noto = '/usr/share/fonts', faces = { 'emoji.ttf': 'truetype/noto/NotoColorEmoji.ttf', 'cjk.ttc': 'opentype/noto/NotoSansCJK-Regular.ttc', ...Object.fromEntries(['Arabic', 'Hebrew', 'Thai', 'Devanagari', 'Bengali', 'Tamil', 'Armenian', 'Georgian'].map((n) => [`${n.toLowerCase()}.ttf`, `truetype/noto/NotoSans${n}-Regular.ttf`])) }

const code = ['studio.js', 'barvis.js', 'ear.bin', 'skiko.js', 'skiko.wasm', 'engine.js', 'engine.wasm', 'engine.worker.js', 'engine-host.js', 'store.js', 'm4a.js', 'aac.js', 'aac.wasm', 'worklet.js', 'slow.json', 'deivox_mark.png', 'deivox_lockup.png', 'onest.ttf', 'symbols.ttf']
const hash = createHash('sha256')
for (const f of code) hash.update(readFileSync(join(site, f)))
const id = hash.digest('hex').slice(0, 12)
rmSync(to, { recursive: true, force: true })
mkdirSync(join(to, 'v', id), { recursive: true })
for (const f of code) copyFileSync(join(site, f), join(to, 'v', id, f))
cpSync(join(site, 'kits'), join(to, 'kits'), { recursive: true })
cpSync(join(site, 'barvis'), join(to, 'barvis'), { recursive: true })
for (const f of readdirSync(site)) if (/^(starter\.|assets\.json)/.test(f)) copyFileSync(join(site, f), join(to, f))
mkdirSync(join(to, 'fonts'))
for (const [f, from] of Object.entries(faces)) if (existsSync(join(noto, from))) copyFileSync(join(noto, from), join(to, 'fonts', f)); else console.warn(`no ${f}: ${from} isn't installed`)
writeFileSync(join(to, 'build.json'), JSON.stringify({ id }))
console.log(`studio ${id}`)

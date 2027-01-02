import { options, androidTests } from './config.mjs';
import { mkdir, unlink } from 'node:fs/promises';
import { captureDir, manifest, pngNames } from './captures.mjs';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('../../', import.meta.url));
const opt = options(process.argv.slice(2));
const out = captureDir(root,opt);
await mkdir(out, {recursive:true});
await unlink(out+'/capture.json').catch(e=>{if(e.code!=='ENOENT') throw e});
for(const n of await pngNames(out)) await unlink(out+'/'+n);
if (opt.mode === 'web') {
  const { preview } = await import('./web.mjs');
  await preview(opt, out, root);
} else {
  // The existing Roborazzi test task; no APK or emulator required.
  const filters = androidTests[opt.screen].flatMap(n => ['--tests', 'org.paw.app.snap.' + n]);
  const args = ['--console=plain', '--max-workers=4', '-PvaPreview=true', ':app:testDebugUnitTest', '--rerun', ...filters,
    '-PvaUiPreviewSize=' + opt.width + 'x' + opt.height, '-PvaUiPreviewOut=' + out];
  const windows = process.platform === 'win32';
  // Gradle's batch wrapper must be launched through cmd on Windows. Quotes
  // protect worktree paths containing spaces; only the output path is dynamic.
  const invocation = windows
    ? [process.env.ComSpec || 'cmd.exe', ['/d','/s','/c', `gradlew.bat ${args.map(a => '"' + a + '"').join(' ')}`]]
    : ['./gradlew', args];
  await new Promise((ok,no) => {
    const child = spawn(invocation[0], invocation[1], {cwd:root, stdio:'inherit', windowsVerbatimArguments:windows});
    child.once('error',no);
    child.once('exit',code => code === 0 ? ok() : no(Error('Gradle exited ' + code)));
  });
}
await manifest(out,opt,process.env.GITHUB_SHA);
console.log('Screenshots:', out);

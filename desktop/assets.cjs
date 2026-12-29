const fs = require('node:fs');
const path = require('node:path');
const types = { html:'text/html; charset=utf-8', js:'text/javascript', css:'text/css', json:'application/json', wasm:'application/wasm', png:'image/png', svg:'image/svg+xml', webmanifest:'application/manifest+json', ttf:'font/ttf', woff2:'font/woff2', txt:'text/plain' };
function bundle(root, origin, network) {
  const headers = Object.fromEntries(fs.readFileSync(path.join(root, '_headers'), 'utf8').split('\n').slice(1).filter((line, i, lines) => i < lines.findIndex(v => v.startsWith('/'))).map(line => {
    const at = line.indexOf(':'); return [line.slice(0,at).trim(),line.slice(at+1).trim()];
  }));
  return async request => {
    const u = new URL(request.url);
    if (u.origin !== origin || request.method !== 'GET' || /^\/(v1|i|s|artist)\/|^\/(rules|privacy|terms|takedown|delete-account|child-safety)$/.test(u.pathname)) return network(request);
    if (u.pathname === '/sw.js') return new Response(null, {status:404});
    let route;
    try { route = decodeURIComponent(u.pathname.slice(1)); } catch { return new Response(null,{status:400}); }
    const name = route.startsWith('studio/a/') || /^(js|icons|fonts|studio|licenses)\//.test(route) && /\.[^/]+$/.test(route) || ['app.css','manifest.webmanifest','get.json','get-windows.json'].includes(route) ? route : 'index.html';
    if (name.includes('..') || name.includes('\\') || name.includes(':') || name.includes('\0')) return new Response(null,{status:400});
    try {
      const bytes = await fs.promises.readFile(path.join(root, name));
      return new Response(bytes, {headers: {...headers, 'Cache-Control':'no-store', 'Content-Type': types[path.extname(name).slice(1)] || 'application/octet-stream'}});
    } catch { return new Response(null, {status:404}); }
  };
}
module.exports = bundle;

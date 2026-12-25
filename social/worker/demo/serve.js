// The whole social server on this machine, with the demo town in it:
//   node social/worker/demo/serve.js [port]
// With --first-day there is only the owner's account, as after the update.
// Prints one line of JSON when it is ready: the port, everyone's sign-in
// token, and the ids of what is worth looking at.

import { createServer } from 'node:http';
import { handle } from '../src/index.js';
import { firstDay, town } from './town.js';

// In the first half hour after midnight UTC the town's evening would lie ahead of
// now, and what is said in it would be older than what was. So its clock runs fast then.
let ahead = Math.max(0, 3600_000 - (Date.now() % 86400_000));
const t = process.argv.includes('--first-day') ? firstDay(Date.now() + ahead) : await town(Date.now() + ahead);
t.w.env.clock = () => Date.now() + ahead;
const lately = []; // the last requests, for a test that wants to know what it asked
const server = createServer(async (req, res) => {
  const parts = [];
  // A phone that hangs up halfway is no reason to fall over.
  try { for await (const x of req) parts.push(x); } catch { return res.destroy(); }
  const body = parts.length ? Buffer.concat(parts) : undefined;
  // Lets a test wait out a song without waiting: POST /demo/later {"ms": 90000}
  if (req.url === '/demo/log') return res.end(lately.join('\n'));
  // And makes someone a member, or not: POST /demo/member {"handle": "sots", "days": 14}
  if (req.url === '/demo/member') {
    const { handle: who, days } = JSON.parse(body);
    t.w.env.DB.db.prepare(`UPDATE users SET premium_until = ? WHERE handle = ?`).run(days ? Date.now() + ahead + days * 86400_000 : 0, who);
    return res.end('{}');
  }
  if (req.url === '/demo/now') return res.end(String(Date.now() + ahead));
  if (req.url === '/demo/later') {
    ahead += JSON.parse(body).ms;
    return res.end('{}');
  }
  const out = await handle(new Request(`http://${req.headers.host}${req.url}`, { method: req.method, headers: Object.entries(req.headers).filter(([k]) => k !== 'connection' && k !== 'transfer-encoding'), body: ['GET', 'HEAD'].includes(req.method) ? undefined : body }), t.w.env);
  const data = Buffer.from(await out.arrayBuffer());
  const head = Object.fromEntries(out.headers);
  lately.push(`${req.method} ${req.url} ${out.status}`);
  if (lately.length > 25) lately.shift();
  if (out.status >= 500) console.error(req.method, req.url, out.status, data.toString().slice(0, 300));
  res.writeHead(out.status, { ...head, 'content-length': data.length });
  res.end(data);
});
server.listen(Number(process.argv[2]) || 0, '127.0.0.1', () => {
  const { w, people, ...ids } = t;
  console.log(JSON.stringify({ port: server.address().port, tokens: Object.fromEntries(Object.entries(people).map(([k, v]) => [k, v.token])), ...ids }));
});

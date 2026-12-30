import { fail, json, now, newId, int, str } from './util.js';

const REPO = 'trizen1337-arch/Vocal-Alchemy-Native';
const RELEASES = `https://github.com/${REPO}/releases`;
const MANIFEST = 'Deivox-release.json';

async function readBytes(response, limit) {
  const reader = response.body?.getReader();
  const bytes = new Uint8Array(limit);
  let at = 0;
  try {
    while (reader) {
      const { done, value } = await reader.read();
      if (done) break;
      if (at + value.length > limit) fail(413, 'release_payload_too_large');
      bytes.set(value, at);
      at += value.length;
    }
    return bytes.subarray(0, at);
  } finally {
    await reader?.cancel();
  }
}

function decode(bytes) {
  try { return JSON.parse(new TextDecoder().decode(bytes)); }
  catch { fail(400, 'bad_release_payload'); }
}

async function signedPayload(request, secret) {
  const signature = /^sha256=([a-f0-9]{64})$/.exec(request.headers.get('x-hub-signature-256'));
  if (!signature) fail(401, 'bad_release_signature');
  const bytes = await readBytes(request, 256 * 1024);
  const key = await crypto.subtle.importKey('raw', new TextEncoder().encode(secret), { name: 'HMAC', hash: 'SHA-256' }, false, ['verify']);
  const mac = Uint8Array.from(signature[1].match(/../g), (hex) => parseInt(hex, 16));
  if (!(await crypto.subtle.verify('HMAC', key, mac, bytes))) fail(401, 'bad_release_signature');
  return decode(bytes);
}

export async function receive(request, env, fetchRelease = fetch) {
  if (!env.NEWS_RELEASE_WEBHOOK_SECRET) fail(404, 'not_found');
  const event = await signedPayload(request, env.NEWS_RELEASE_WEBHOOK_SECRET);
  if (request.headers.get('x-github-event') !== 'release' || event.action !== 'published' || event.repository?.full_name !== REPO) {
    return json({ ignored: true });
  }
  const release = event.release;
  const tag = release?.tag_name;
  const version = /^deivox-v(\d+\.\d+\.\d+(?:-[a-z0-9.]+)?)$/.exec(tag)?.[1];
  if (!version || release.draft !== false || !release.published_at || !Array.isArray(release.assets)) return json({ ignored: true });

  const asset = (name) => release.assets.find((entry) =>
    entry.name === name && entry.state === 'uploaded' && Number.isSafeInteger(entry.size) && entry.size > 0
    && entry.browser_download_url === `${RELEASES}/download/${tag}/${name}`);
  const manifest = asset(MANIFEST);
  if (!manifest) return json({ ignored: true }); // older and unrelated releases
  const apk = asset(`Deivox-${version}.apk`);
  if (!apk || manifest.size > 4096) fail(422, 'unverified_release');
  const manifestResponse = await fetchRelease(manifest.browser_download_url);
  if (!manifestResponse.ok) fail(502, 'release_manifest_unavailable');
  const data = decode(await readBytes(manifestResponse, 4096));
  if (data?.tag !== tag || data.commit !== release.target_commitish || !/^[a-f0-9]{40}$/.test(data.commit) ||
      data.apk?.name !== apk.name || data.apk.bytes !== apk.size || !/^[a-f0-9]{64}$/.test(data.apk.sha256)) fail(422, 'unverified_release');
  const code = int(data.androidCode, { min: 1, max: 2_000_000_000, name: 'version code' });

  if (await env.DB.prepare('SELECT id FROM news WHERE release_code = ?').bind(code).first()) return json({ duplicate: true });
  const file = await fetchRelease(apk.browser_download_url, { headers: { Range: 'bytes=0-3' } });
  if (file.status !== 206 || file.headers.get('content-range') !== `bytes 0-3/${apk.size}`) {
    await file.body?.cancel();
    fail(502, 'release_download_unavailable');
  }
  if ((await readBytes(file, 4)).join(',') !== '80,75,3,4') fail(502, 'release_download_unavailable');

  const owner = await env.DB.prepare(`SELECT id FROM users WHERE owner = 1 AND banned = 0 AND deleted = 0`).first();
  if (!owner) fail(409, 'no_release_owner');
  const name = str(data.name, { min: 1, max: 40, name: 'version' });
  const id = newId('y_');
  const at = now(env);
  const title = `Deivox ${name} is available`;
  const text = 'The direct Android download is available. If you installed from Google Play, use Google Play to check for updates.';
  const url = apk.browser_download_url;
  // Create the notice and News in one D1 transaction. Manual notices survive,
  // and deleting or archiving News leaves a key that prevents replay.
  const [, result] = await env.DB.batch([
    env.DB.prepare(`INSERT INTO releases (code, name, notes, url, created_at)
      SELECT ?, ?, ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM news WHERE release_code = ?)
      ON CONFLICT(code) DO NOTHING`).bind(code, name, 'Optional update for direct Android installs.', url, at, code),
    env.DB.prepare(`INSERT INTO news (id, user_id, title, body, link, created_at, release_code)
      VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT(release_code) DO NOTHING`).bind(id, owner.id, title, text, `${RELEASES}/tag/${tag}`, at, code),
  ]);
  return json(result.meta.changes ? { id, code } : { duplicate: true }, result.meta.changes ? 201 : 200);
}

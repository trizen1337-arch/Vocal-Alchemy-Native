import * as ambassador from './ambassador.js';
import { fail, json, privateJson, body, now, newId, int, str } from './util.js';
import { requireUser, requireAdmin } from './auth.js';
import { logged } from './team.js';
import { imagePath } from './views.js';
import { setPicture, dropPicture, serve } from './media.js';

const view = (r) => ({
  ...(r.id.startsWith('yb_') ? { author: ambassador.bot } : {}),
  id: r.id, title: r.title, body: r.body, picture: imagePath(r.picture), target: r.target, pinned: !!r.pinned, at: r.created_at,
  ...(r.formatted_body != null ? { formattedBody: r.formatted_body } : {}),
  ...(r.link ? { link: r.link } : {}),
});
const ownerView = (r) => ({
  ...view(r), status: r.status, releaseCode: r.release_code,
  ...(r.status === 'archived' && r.picture ? { picture: `/v1/admin/news/${r.id}/picture` } : {}),
});

async function ownerOf(request, env) {
  const user = await requireUser(request, env);
  requireAdmin(user);
  if (!user.owner) fail(403, 'owner_only', 'Only the owner manages announcements');
  return user;
}

const targetOf = (target) => /^(contest|battle|track|playlist|crew):[\w-]+$|^(beatday|clash|judge|top)$/.test(target || '') ? target : '';

function linkOf(value) {
  const link = str(value, { max: 300, name: 'link' });
  if (!link) return '';
  const url = URL.canParse(link) && new URL(link);
  if (!url || url.protocol !== 'https:' || url.username || url.password || /[\s\\]/.test(link)) {
    fail(400, 'bad_link', 'Enter an HTTPS link without spaces or credentials');
  }
  return url.href;
}

const plainText = (text) => text.replace(/\*\*([^*\n]+)\*\*|\*([^*\n]+)\*/g, (_, bold, italic) => bold ?? italic);
const contentOf = (b) => {
  if (b.formattedBody !== undefined) {
    const formatted = str(b.formattedBody, { max: 2000, name: 'text' });
    return [plainText(formatted), formatted];
  }
  return [b.body ? str(b.body, { max: 2000, name: 'text' }) : '', null];
};

/** The signed-in public listing and its existing timestamp cursor. */
export async function list(request, env, url) {
  const viewer = await requireUser(request, env);
  const filter = await ambassador.allowed(env,viewer,'POSTS') ? '' : "AND id NOT GLOB 'yb_*'";
  const before = Number(url.searchParams.get('before')) || Number.MAX_SAFE_INTEGER;
  const rows = (await env.DB.prepare(
    url.searchParams.get('pinned') === '1'
      ? `SELECT * FROM news WHERE status = 'live' ${filter} AND pinned = 1 AND created_at < ? ORDER BY created_at DESC LIMIT 1`
      : `SELECT * FROM news WHERE status = 'live' ${filter} AND created_at < ? ORDER BY created_at DESC LIMIT 20`,
  ).bind(before).all()).results;
  return privateJson({ news: rows.map(view), next: rows.length === 20 ? rows[19].created_at : null });
}

export async function manage(request, env, url) {
  await ownerOf(request, env);
  const status = url.searchParams.get('archived') === '1' ? 'archived' : 'live';
  const before = url.searchParams.get('before');
  const rows = (await (before
    ? env.DB.prepare(`SELECT * FROM news WHERE status = ? AND (created_at, id) < (SELECT created_at, id FROM news WHERE id = ?) ORDER BY created_at DESC, id DESC LIMIT 21`).bind(status, before)
    : env.DB.prepare(`SELECT * FROM news WHERE status = ? ORDER BY created_at DESC, id DESC LIMIT 21`).bind(status)).all()).results;
  return json({ news: rows.slice(0, 20).map(ownerView), next: rows.length > 20 ? rows[19].id : null });
}

const keepOnlyPin = (env, id) => env.DB.prepare(
  `UPDATE news SET pinned = 0 WHERE pinned = 1 AND id <> ? AND EXISTS (SELECT 1 FROM news WHERE id = ? AND status = 'live' AND pinned = 1)`,
).bind(id, id);

export async function create(request, env) {
  const owner = await ownerOf(request, env);
  const b = await body(request);
  const official = b.asBarvis === true;
  if (official && !await ambassador.allowed(env,owner,'POSTS')) fail(403,'ambassador_disabled');
  const id = newId(official ? 'yb_' : 'y_');
  const [text, formatted] = contentOf(b);
  const code = b.releaseCode == null ? null : int(b.releaseCode, { min: 1, max: 2_000_000_000, name: 'version code' });
  if (code !== null && !(await env.DB.prepare('SELECT code FROM releases WHERE code = ?').bind(code).first())) {
    fail(400, 'no_release', 'Publish the version notification before linking this announcement');
  }
  const insert = env.DB.prepare(`INSERT INTO news (id, user_id, title, body, formatted_body, link, target, pinned, created_at, release_code)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT(release_code) DO NOTHING`).bind(
    id, owner.id, str(b.title, { min: 2, max: 80, name: 'title' }), text, formatted,
    linkOf(b.link ?? ''), targetOf(b.target), b.pinned === true ? 1 : 0, now(env), code,
  );
  const [result] = await env.DB.batch([
    insert,
    ...(b.pinned === true ? [keepOnlyPin(env, id)] : []),
    env.DB.prepare(`INSERT INTO mod_actions (id, admin_id, action, target_type, target_id, created_at)
      SELECT ?, ?, 'news', 'news', ?, ? WHERE EXISTS (SELECT 1 FROM news WHERE id = ?)`)
      .bind(newId('m_'), owner.id, id, now(env), id),
  ]);
  if (!result.meta.changes) fail(409, 'release_already_announced', 'This version already has an announcement');
  return json({ id }, 201);
}

async function rowOf(env, id) {
  return (await env.DB.prepare(`SELECT * FROM news WHERE id = ? AND status IN ('live', 'archived')`).bind(id).first()) || fail(404, 'no_news');
}

export async function edit(request, env, id) {
  const owner = await ownerOf(request, env);
  const row = await rowOf(env, id);
  const b = await body(request);
  if (id.startsWith('yb_') && b.status !== 'archived' && !await ambassador.allowed(env,owner,'POSTS')) fail(403,'ambassador_disabled');
  const edits = {};
  if (b.title !== undefined) edits.title = str(b.title, { min: 2, max: 80, name: 'title' });
  if (b.body !== undefined || b.formattedBody !== undefined) [edits.body, edits.formatted_body] = contentOf(b);
  if (b.target !== undefined) edits.target = targetOf(b.target);
  if (b.link !== undefined) edits.link = linkOf(b.link);
  if (b.status !== undefined) {
    if (!['live', 'archived'].includes(b.status)) fail(400, 'bad_status');
    edits.status = b.status;
  }
  if (b.pinned !== undefined && typeof b.pinned !== 'boolean') fail(400, 'bad_field', 'Pinned must be true or false');
  if (b.pinned && (edits.status ?? row.status) !== 'live') fail(400, 'bad_status', 'Restore this announcement before pinning it');
  if (edits.status === 'archived' || b.pinned === false) edits.pinned = 0;
  const columns = Object.keys(edits);
  const writes = columns.length ? [env.DB.prepare(`UPDATE news SET ${columns.map((key) => `${key} = ?`).join(', ')}
    WHERE id = ? AND status IN ('live', 'archived')`).bind(...Object.values(edits), id)] : [];
  if (b.pinned) writes.push(
    env.DB.prepare(`UPDATE news SET pinned = 1 WHERE id = ? AND status = 'live'`).bind(id), keepOnlyPin(env, id),
  );
  if (!writes.length) fail(400, 'bad_field', 'Choose a change to save');
  await env.DB.batch([...writes, logged(env, owner, 'edit_news', 'news', id)]);
  return json({ news: ownerView(await rowOf(env, id)) });
}

export async function previewPicture(request, env, id) {
  await ownerOf(request, env);
  const row = await rowOf(env, id);
  if (!row.picture) fail(404, 'no_picture');
  return serve(env, row.picture, 'private, no-store');
}

export async function picture(request, env, id) {
  const owner = await ownerOf(request, env);
  const row = await rowOf(env, id);
  if (id.startsWith('yb_')) fail(400,'text_only');
  const photo = await setPicture(request, env, owner, { kind: 'news', table: 'news', column: 'picture', id, old: row.picture, on: true });
  return json({ news: view({ ...row, picture: photo }) });
}

export async function remove(request, env, id) {
  const owner = await ownerOf(request, env);
  const row = await rowOf(env, id);
  await dropPicture(env, row.picture);
  // Remove the content and keep only the release association for replay protection.
  await env.DB.batch([env.DB.prepare(`UPDATE news SET status = 'removed', picture = NULL, title = '', body = '',
    formatted_body = NULL, link = '', target = '', pinned = 0 WHERE id = ?`).bind(id), logged(env, owner, 'unnews', 'news', id)]);
  return json({ ok: true });
}

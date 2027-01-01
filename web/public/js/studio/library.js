// Studio Library metadata only: the editable song itself stays in SharedDesk.
const label = p => p?.displayName?.trim() || p?.handle || '';
export function libraryProjects(songs) {
  if (!Array.isArray(songs)) throw new Error('Invalid shared project list');
  return songs.filter(s => s && typeof s.id === 'string' && s.id && typeof s.title === 'string' &&
    ['in', 'asked', 'wants'].includes(s.you)).map(s => {
    const canOpen = s.you === 'in' && s.status === 'open';
    const host = label(s.host) || 'Collaboration';
    const count = Math.max(0, (Array.isArray(s.people) ? s.people.length : 0) - 1);
    const summary = s.you === 'asked' ? 'Invitation from ' + host
      : s.you === 'wants' ? 'Waiting for approval' : s.status === 'posted' ? host + ' · Published'
      : count ? host + ' + ' + count + (count === 1 ? ' other' : ' others') : host;
    const editor = canOpen && s.inStudio?.live === true && !s.inStudio?.you ? label(s.inStudio.who) : '';
    return { id: s.id, title: s.title, summary, updatedAt: Number.isFinite(s.updatedAt) ? s.updatedAt : 0,
      owned: s.yours === true, fresh: canOpen && s.fresh === true, version: Number.isInteger(s.version) ? s.version : 0,
      presence: editor ? editor + ' is in Studio' : '', canOpen };
  });
}

// A view-scoped poll: account/visibility/network changes invalidate outstanding
// requests immediately, even if the transport does not honour cancellation.
export function libraryFeed(context, request, publish, { interval = 15_000, timeout = 8_000 } = {}) {
  let current = '', epoch = 0, timer, pending, disposed = false;
  const identity = () => JSON.stringify(context());
  const clear = () => { clearTimeout(timer); pending?.abort(); pending = null; };
  const send = (c, status, projects = []) => publish({ signedIn: !!c.account, status, projects });
  const valid = e => !disposed && e === epoch && current === identity();
  async function poll(c, e) {
    if (!valid(e)) return;
    const controller = new AbortController();
    pending = controller;
    // Race the request so even a stalled transport cannot retain stale presence.
    let deadline;
    try {
      const songs = await Promise.race([request(controller.signal), new Promise((_, reject) => {
        controller.signal.addEventListener('abort', () => reject(new Error('cancelled')), { once: true });
        deadline = setTimeout(() => controller.abort(), timeout);
      })]);
      if (valid(e)) send(c, '', libraryProjects(songs));
    } catch {
      if (valid(e)) send(c, 'Shared projects unavailable · local songs still work');
    } finally {
      clearTimeout(deadline);
      if (pending === controller) pending = null;
      if (valid(e)) timer = setTimeout(() => poll(c, e), interval);
    }
  }
  function refresh() {
    if (disposed) return;
    const c = context(), key = JSON.stringify(c);
    if (key === current) return;
    current = key;
    const e = ++epoch;
    clear();
    if (!c.account) send(c, 'Sign in for collaborations');
    else if (!c.online) send(c, 'Offline · local projects');
    else if (!c.visible) send(c, '');
    else { send(c, 'Getting collaborations…'); void poll(c, e); }
  }
  return { refresh, dispose() { disposed = true; ++epoch; clear(); } };
}

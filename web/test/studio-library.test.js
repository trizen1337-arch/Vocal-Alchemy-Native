import test from 'node:test';
import assert from 'node:assert/strict';
import { libraryFeed, libraryProjects } from '../public/js/studio/library.js';

const record = (extra = {}) => ({ id: 'o_123', title: 'Song', status: 'open', you: 'in',
  host: { handle: 'host' }, people: [{}, {}], updatedAt: 5,
  inStudio: { who: { displayName: 'Editor' }, live: true, you: false }, ...extra });
const turn = () => new Promise(resolve => setImmediate(resolve));
const later = () => { let resolve; const promise = new Promise(r => { resolve = r; }); return { promise, resolve }; };

test('only recent member editing presence is displayed; pending invitations route to details', () => {
  const [live, stale, oldServer, invited, requested, posted, self] = libraryProjects([
    record(), record({ inStudio: { who: { handle: 'editor' }, live: false } }),
    record({ inStudio: { who: { handle: 'editor' } } }), record({ you: 'asked' }),
    record({ you: 'wants' }), record({ status: 'posted' }), record({ inStudio: { who: { handle: 'self' }, live: true, you: true } }),
  ]);
  assert.equal(live.presence, 'Editor is in Studio');
  for (const project of [stale, oldServer, invited, requested, posted, self]) assert.equal(project.presence, '');
  for (const project of [invited, requested, posted]) assert.equal(project.canOpen, false);
  assert.equal(invited.summary, 'Invitation from host');
  assert.equal(libraryProjects([record({ you: null })]).length, 0);
});

test('offline, hidden and changed accounts clear presence and abort stale requests', async () => {
  let context = { account: 'a', visible: true, online: true };
  const pending = [], seen = [];
  const feed = libraryFeed(() => context, signal => {
    const d = later(); pending.push({ ...d, signal }); return d.promise;
  }, data => seen.push(data));
  try {
    feed.refresh();
    pending[0].resolve([record()]);
    await turn();
    assert.equal(seen.at(-1).projects[0].presence, 'Editor is in Studio');
    context = { ...context, online: false }; feed.refresh();
    assert.deepEqual(seen.at(-1).projects, []);
    context = { ...context, online: true }; feed.refresh();
    context = { ...context, visible: false }; feed.refresh();
    assert.equal(pending[1].signal.aborted, true);
    pending[1].resolve([record({ title: 'old private song' })]); await turn();
    assert.deepEqual(seen.at(-1).projects, []);
    context = { ...context, visible: true }; feed.refresh();
    context = { ...context, account: 'b' }; feed.refresh();
    assert.equal(pending[2].signal.aborted, true);
    pending[2].resolve([record({ title: 'account A' })]);
    pending[3].resolve([record({ title: 'account B' })]); await turn();
    assert.equal(seen.at(-1).projects[0].title, 'account B');
    context = { ...context, account: '' }; feed.refresh();
    assert.equal(seen.at(-1).signedIn, false);
    assert.deepEqual(seen.at(-1).projects, []);
  } finally { feed.dispose(); }
});

test('stalled fetch clears the library instead of keeping stale presence', async () => {
  const c = { account: 'a', visible: true, online: true };
  let fail;
  const unavailable = new Promise(resolve => { fail = resolve; });
  const feed = libraryFeed(() => c, () => new Promise(() => {}), data => {
    if (data.status.startsWith('Shared projects unavailable')) fail(data);
  }, { timeout: 5 });
  try {
    feed.refresh();
    assert.deepEqual((await unavailable).projects, []);
  } finally { feed.dispose(); }
});

test('Mine uses server ownership and only open members see new versions', () => {
  const [host, guest, asked] = libraryProjects([
    record({ yours: true, fresh: true, version: 6 }),
    record({ yours: false, fresh: false }),
    record({ you: 'asked', fresh: true }),
  ]);
  assert.equal(host.owned, true);
  assert.equal(host.fresh, true);
  assert.equal(host.version, 6);
  assert.equal(guest.owned, false);
  assert.equal(guest.version, 0);
  assert.equal(asked.fresh, false);
});

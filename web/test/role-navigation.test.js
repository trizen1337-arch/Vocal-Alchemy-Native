import test from 'node:test';
import assert from 'node:assert/strict';
import { session } from '../public/js/core.js';

// Session routing, without a network, a real account or a browser.
test('artists and listeners arrive at different homes, with an artist-only Radio Feed section', () => {
  const visited = [];
  globalThis.history = {
    pushState: (_state, _title, path) => visited.push(path),
    replaceState: (_state, _title, path) => visited.push(path),
  };
  session.pulse = () => {};
  session.arrive({ user: { id: 'artist-test', hereFor: 'both' } });
  assert.equal(session.tab, 'feed');
  session.selectFeedSection(4);
  assert.equal(session.tab, 'radio');
  assert.equal(visited.at(-1), '/radio');
  session.selectFeedSection(1);
  assert.equal(session.tab, 'feed');
  assert.equal(session.feedSection, 1);
  assert.equal(visited.at(-1), '/');
  session.arrive({ user: { id: 'listener-test', hereFor: 'listen' } });
  assert.equal(session.tab, 'radio');
  assert.equal(session.feedSection, 0);
  session.select('feed');
  session.selectFeedSection(4);
  assert.equal(session.tab, 'feed'); // no artist-only Feed Radio section
  session.select('radio');
  assert.equal(session.tab, 'radio');
});

import test from 'node:test';
import assert from 'node:assert/strict';
import { canShareSongLink, resolveSongLink } from '../public/js/song-links.js';

const origin = 'https://deivox.example';
const song = { id: 't_test', kind: 'song' };
const path = '/s/t_test';
const canonical = 'https://public.example' + path;
const mustNotPublish = () => assert.fail('This action must not publish a song');

test('sharing an existing song prefers its canonical URL, even without a legacy field', async () => {
  for (const link of [path, undefined]) {
    const shared = { ...song, link, publicShareUrl: canonical };
    assert.equal(canShareSongLink(shared, false), true);
    assert.equal(await resolveSongLink(shared, false, origin, mustNotPublish), canonical);
  }
});

test('owners can generate a link from either share action, including direct copy', async () => {
  const events = [];
  assert.equal(canShareSongLink(song, true), true);
  const url = await resolveSongLink(song, true, origin, async () => {
    events.push('publish');
    return { ...song, link: path, publicShareUrl: canonical };
  });
  assert.deepEqual(events, ['publish']);
  assert.equal(url, canonical);
});

test('legacy links must match the exact relative public path', async () => {
  assert.equal(await resolveSongLink({ ...song, link: path }, false, origin, mustNotPublish), origin + path);
  assert.equal(await resolveSongLink({ ...song, link: path, publicShareUrl: 'bad' }, false, origin, mustNotPublish), origin + path);
  for (const link of ['//other.example' + path, '/track/t_test', '/s/other', path + '?x', path + '/audio']) {
    assert.equal(await resolveSongLink({ ...song, link }, true, origin, mustNotPublish), null);
  }
});

test('missing, malformed, and mismatched publishing responses provide no destination', async () => {
  for (const published of [undefined, {}, song, { id: 'other', link: '/s/other' },
    ...['http://public.example' + path, 'javascript:alert(1)', canonical + '#', canonical + '?',
      'https://user@public.example' + path, 'https://public.example/s/other',
      'https://public.example/extra/../s/t_test', 'https://public.example:bad' + path,
    ].map(publicShareUrl => ({ ...song, publicShareUrl }))]) {
    assert.equal(await resolveSongLink(song, true, origin, async () => published), null);
  }
});

test('non-owners cannot generate links and photos cannot be shared as songs', async () => {
  const photo = { ...song, kind: 'photo', link: path };
  assert.equal(canShareSongLink(song, false), false);
  assert.equal(canShareSongLink(photo, true), false);
  assert.equal(await resolveSongLink(song, false, origin, mustNotPublish), null);
  assert.equal(await resolveSongLink(photo, true, origin, mustNotPublish), null);
  assert.equal(await resolveSongLink({ ...song, id: '../other' }, true, origin, mustNotPublish), null);
});

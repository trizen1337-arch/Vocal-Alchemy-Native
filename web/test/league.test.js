import { test } from 'node:test';
import assert from 'node:assert/strict';
import { goalOf, goalQuery, says } from '../public/js/goals.js';

test('the selected league match survives a studio round trip without changing casual calls', () => {
  for (const g of [{kind:'callout',who:null}, {kind:'callout',who:'alpha'}, {kind:'callout',who:'alpha',matchup:'w_123',round:3}]) {
    const parsed = goalOf(new URLSearchParams(goalQuery(g)));
    assert.deepEqual(parsed, g);
    if (g.matchup) assert.equal(says(parsed), 'League round 3 · @alpha');
  }
});

import test from 'node:test';
import assert from 'node:assert/strict';
import { passwordKey, emailPasswordKey } from '../public/js/password.js';

// The same numbers stand in the Android app's test (SocialClientTest.kt), so one account opens in both.
test('the website makes the key the Android app makes', async () => {
  assert.equal(await passwordKey('@SotS ', 'three words here'), 'Dhzc7xmfvWRGDffug6hR-zizNWKLHS8q7-Kwrgisc4I');
  assert.equal(await passwordKey('sots', 'three words here'), 'Dhzc7xmfvWRGDffug6hR-zizNWKLHS8q7-Kwrgisc4I');
});

test('an email and a password typed another way still make the same key', async () => {
  assert.equal(await emailPasswordKey(' Artist@GMAIL.com ', 'caf\u00e9 on 5th'), await emailPasswordKey('artist@gmail.com', 'cafe\u0301 on 5th'));
  assert.equal(await emailPasswordKey('artist@gmail.com', 'caf\u00e9 on 5th'), 'nBPgFry_fKmK9DnzVv9n3mefmPFYRSpi2H6a7bxNFlM');
});

// The studio's list of songs, for the tours: where a song is on a phone 412 wide, under the Studio Library's
// name and its three filters. "Mine" has this device's songs only, so no song shared in the invented town is in the way.
import assert from 'node:assert/strict';

export const MINE = [206, 133], FIRST = [175, 191], MORE = [370, 191], SHARE = [206, 240];
const rest = (ms) => new Promise((r) => setTimeout(r, ms));
export const stateOf = (page) => page.evaluate(() => import('/js/studio/room.js').then(({ room }) => room.controls?.state()));

export async function mine(page) { await page.touchscreen.tap(...MINE); await rest(700); }
/** Opens the newest of this device's songs with a tap on it, and says so when it didn't open. */
export async function openFirst(page, wait = 2500) {
  await mine(page); await page.touchscreen.tap(...FIRST);
  for (const t = Date.now(); (await stateOf(page)) !== 'song'; await rest(200)) assert.ok(Date.now() - t < 20_000, 'a tap on the first song opens it');
  await rest(wait);
}

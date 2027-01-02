// The studio's list of songs, for the tours: where a song is on a phone 412 wide, under the Studio Library's
// name and its three filters. "Mine" has this device's songs and the shared ones somebody started themselves, and the
// invented town has one of those, newer than the rest. These tours are about the songs on the device, so the list is
// looked at the way it is without a connection: the library says so itself and keeps to what is here.
import assert from 'node:assert/strict';

export const MINE = [206, 137], FIRST = [175, 205], MORE = [374, 205], SHARE = [206, 262];
const rest = (ms) => new Promise((r) => setTimeout(r, ms));
export const stateOf = (page) => page.evaluate(() => import('/js/studio/room.js').then(({ room }) => room.controls?.state()));

/** Tells the library there is no connection, or that it's back. Nothing else is cut off. */
export const line = (page, on) => page.evaluate((on) => {
  if (on) delete navigator.onLine; else Object.defineProperty(navigator, 'onLine', { configurable: true, get: () => false });
  dispatchEvent(new Event(on ? 'online' : 'offline'));
}, on);
export async function mine(page) { await line(page, false); await rest(300); await page.touchscreen.tap(...MINE); await rest(700); }
/** Opens the newest of this device's songs with a tap on it, and says so when it didn't open. */
export async function openFirst(page, wait = 2500) {
  await mine(page); await page.touchscreen.tap(...FIRST);
  for (const t = Date.now(); (await stateOf(page)) !== 'song'; await rest(200)) assert.ok(Date.now() - t < 20_000, 'a tap on the first song opens it');
  await line(page, true); await rest(wait);
}

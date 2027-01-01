# The page for people from BandLab

`/from-bandlab`, written by the website's own Worker (`fromBandlab` in `web/src/worker.js`). **Off, and linked from nowhere.** Going live needs the owner's yes to exactly that.

- **Switch:** the plain variable `FROM_BANDLAB` = `"true"` on the website Worker (`deivox`). Anything else, or nothing, and the address opens the app like any address it doesn't know. The app's server isn't touched and there is no migration.
- **The promise** is the owner's, January 1, 2027: recording, and exporting to one's own device, are always free. Everything else is "free today" and the page says that it can change. Don't widen it; `web/test/worker.test.js` holds it to that.
- **No prices** on it until the shop takes real money.
- `web/public/sw.js` leaves the address alone. Otherwise the page would be kept as the app's first screen and open in its place without a connection.

## Before it is switched on
1. Beta 8 and deivox.win are live.
2. Somebody moved a real BandLab song over by following the page's steps, and the steps were right.
3. A real Android phone and a real iPhone have each recorded a take.
4. There is room for songs: everybody shares 9 GB (PR-017 in `docs/audit/LEDGER.md`).
5. "From your BandLab presets" has a name of Deivox's own (PR-030, `InspectorFx.kt`).
6. The copy for Google Play doesn't link here once the page has prices.
7. BandLab's notice and download steps are read again that day, and the date at the foot is changed.

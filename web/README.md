# Deivox on the web

The Android app as a website, for iPhones and everything else, on the same
accounts, songs, crews, judging and chats.

- `public/` is what the browser gets: plain modules, nothing to build.
- `src/worker.js` stands in front of the social server (`../social/worker`,
  which stays as it is) and keeps the sign-in in a cookie no script can read.
- `test/serve.js` runs all of it on one machine over the demo town:
  `npm run dev`, then open http://localhost:8788/dev/as/sots

`npm test` checks the Worker and that both versions come to the same answers
and say the same words. `test/flows.js` and `test/look.js` drive WebKit and
Chromium; GitHub runs them on every push (`.github/workflows/web.yml`).

Deivox is free software under the GNU GPL, version 3. See `public/licenses`.

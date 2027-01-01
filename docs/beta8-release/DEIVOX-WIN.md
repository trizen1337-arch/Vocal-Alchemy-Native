# Beta 8 at deivox.win

Branch `codex/beta8-deivox-win` from `release/beta8` at `7312f237625df8b72ee98055169c551a092b8feb`. Implementation `626b4eb688a65b7f6d72ab654c639123c76c1c6d`, handoff `9736938`, then the WebKit quota fixture fix in this revision.

Both addresses stay open. Sign in again on the new one. In Studio choose **Bring my songs from the old address**, close other studio tabs after saving, then approve the copy in the old window. Each song is held in memory until its chunks pass size checks and committed atomically. Repeated names get numbered. Existing library keys win. Only playback, cover and Barvis locale preferences cross. Recovery, age, account data and pending posts stay behind. Large songs may exceed available memory.

The origin search also found Android's SocialSession server URLs, web actions.js sharing, the service worker's same-origin filter, demo shop and staging settings. Server views, profile, share, referrals and quiet pages use publicOrigin. Browser invites use the address where they were copied. Existing app fallbacks and Windows home stay unchanged.

## Local checks

- Server and web `npm test` passed 68/68 and 19/19 test files. Desktop passed 8/8 tests. Chromium invite, join and sign-in passed.
- Playwright 1.66.1 on Chromium, WebKit and Firefox tested popup blocking, wrong origin, no space, interruption, repeated copies, collisions, outbox exclusion, lyrics, mixes and audible studio playback. Beta 7's sw.js at c6219e5 matches the installed fixture byte for byte.
- Linux Electron `--smoke-test` passed with the original home and local assets. Browser and Electron runs used the repository's prebuilt studio 63235d7b8780 from site commit b701ec5. Windows itself, a fresh studio build, the full browser tour, staging and live checks remain unverified.

## Release chat only, with Trizen's yes for each step

1. Merge into `release/beta8`, rerun checks and build the website. Keep Android and Windows code 34 and the 18+ rule.
2. After email testing, rehearse with a separate pair in web/src/worker.js, e.g. `https://deivox-staging.risingsunresell.workers.dev` and `https://test.deivox.win`. Leave mail.deivox.win alone.
3. Add custom domain `deivox.win` to Worker `deivox`. Keep `workers_dev = true` on both Workers. No redirects. Check /, /studio, /s/<id>, /privacy and signed-in access before switching links.
4. Deploy deivox-social with existing bindings and both `PUBLIC_SITE_ORIGIN` and `SITE_URL` set to `https://deivox.win`. Keep `https://deivox-social.risingsunresell.workers.dev` and its /v1/stripe webhook.
5. Deploy the website and check both addresses, including a real copy. Set both Google client callback and `GOOGLE_REDIRECT_URI` to `https://deivox.win/v1/google/callback`, superseding HANDOFF.md.
6. Enable `BRING_NOTICE=true` on the web Worker, then downloads, New Year's post and notices. Confirm Cloudflare email within 14 days and keep renewal enabled.

To roll back, remove PUBLIC_SITE_ORIGIN and restore SITE_URL to `https://deivox.risingsunresell.workers.dev`. Keep both addresses serving shared links.

# Listener, artist or both

The owner's words (31 December): sign-up asks which of the three somebody is. "Artist stays as is, only listener mode would
change", with a switch in Settings, "so its not a permanent thing, but someone who just wants to listen or be social will want
a simplified set up".

| What | Where |
| --- | --- |
| `users.here_for`: `listen`, `make` or `both`; everybody from before is `make` | migration 0046 |
| Joining sends `hereFor`, with Google too. An app that doesn't send it is for making music. Changed with `PATCH /v1/me` | `auth.js`, `profile.js` |
| Only the account itself sees it; the privacy page says so | `profile.js`, `pages.js` |
| The question when joining ("Both" is chosen until somebody picks) and "Listener mode" in Settings | `account.js`, `AccountScreens.kt` |
| Which tabs the bar shows | `barTabs` in `app.js`; `Tab.forArtists`, `Tab.forListeners` |
| `session.listener`: the one question every screen asks. It remembers the last answer, so the bar doesn't change after opening | `core.js`, `SocialSession.kt` |

A listener has Feed, Radio, Discover and Me; an artist has Feed, Studio, Radio, Discover and Me. Gone from view: the Studio, contests, beat of the day, crew clash, career, collabs
and beats on Discover, "Not posted" on their page, and the settings about their songs. The + has a station, judging,
battles, a photo, playlists and Barvis, and "Make music too", which brings the whole app.

It is out of the way, not locked: a link, a song's "Record on it" or Barvis still opens the studio, and nothing on the phone or on the
server is deleted by switching. Artists and "both" see exactly what everybody saw before.

Going live: the migration first, then the server. The server from before keeps working on the new database.

Tests: `social/worker/test/here-for.test.js`, `web/test/here-for-browser.js`, `SocialScreens.listener_mode`.

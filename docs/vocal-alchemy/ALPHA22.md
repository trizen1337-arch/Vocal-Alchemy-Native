# Alpha 22: posting that keeps up, counts that hold, your own statistics

Branch `claude/alpha21-social`, on top of alpha 21. The first build after the owner tried alpha 21 on his
S23. Not merged into the baseline, not signed for release, not released.

## Posting

- **Changing the song keeps the rest.** Picture, words, genre and guests stay. Only the suggested name and the
  lyrics that came with the last song go with it, and only when nobody changed them. The same for beats. The
  form also survives another screen opened over it.
- **Ready before you are.** The song is made small while you fill in the form, which says how much there is to send.
- **Much faster.** On the emulator a WAV of three minutes took 51 seconds and takes 4 to 7 now. Nearly all of
  it was waiting: the loop slept 5 ms for every 20 ms of sound. The studio's M4A export and beat import had the
  same wait and share the new loop (`CodecPump.kt`).
- **44.1 kHz files keep their top.** They were resampled by straight lines, which cost 3 dB at 15 kHz.
- **Goes on with the app put away**, with its progress in the notifications. A lost connection is waited out for
  five minutes, and what was sent stays sent. After that, or when the app was closed, it goes on the next time
  the app is opened. Several posts wait in line. What the server turns down can be put back on its form.

## Counts

- The database keeps every number itself (migration 0007), in the same step as the like, play or follow. Before,
  about thirty places in the code did it by hand. In normal use they held; deleting an account left seven kinds
  of numbers wrong.
- **A play is five seconds really heard.** It was five seconds after the tap, also paused or still loading. A listen
  without a connection is kept on the phone and counts for the day it was heard. Songs opened from a chat count.
- Listens on a shared link's page count too, one a day for each connection, apart from the charts.
- The app shows whichever number is newer. It used to hold on to the likes a song had when its page was opened.
- One play a day for each listener and song, and none for the artist, as before. The app says so now.

## Your own statistics

The chart in the corner of your page, or the plays tile. Total plays and the next milestone, respect, the last
7 and 30 days, and for each month plays, listeners, likes, comments, new followers and visitors. Where listeners
are, by state or country, and the hottest songs. All of it open to everyone.

Where a listen came from is added up for the artist and month and not kept with the listener. It shows from five
listeners a month. Who visited a page is never shown, only how many.

## Checked

- The server: 115 tests. One lets a town of people do everything there is at random, thousands of times over, and
  recounts every number after every step. Another has a hundred people like, play and comment at the same moment.
  The new counting also ran on Cloudflare's own engine.
- Uploads against the real server code with someone in between who cuts lines, swallows answers and goes away.
- On an emulator: Post it, app put away at once, line cut halfway, and the song is up 6 seconds later.

## Not checked

Nothing of this has run on a phone. Counting by the database, shared-link listens and the statistics page need
the new version of the social server, which goes live only with the owner's yes. The app works with the old one too;
only the statistics page stays empty.

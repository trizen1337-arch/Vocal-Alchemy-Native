# Alpha 23: ready for a few testers

Branch `claude/alpha21-social`, on top of alpha 22. What was still missing before other people get the app: credit
where it is due, a way to say that something broke, word of a newer version, and rules. Not merged into the baseline,
not signed for release, not released.

## Credits and licenses

Under Settings, on the social side and in the studio. It says that Deivox is built on PAW and since when it has been
changed, that it is free software without a warranty, and links to PAW and to the source of the very commit the app
was built from. Below that every other library, the icons and the lettering, each with its whole license. Until now the
app named none of them, which the GPL asks for. The README is Deivox's own now and names PAW as well.

## Report a problem

- In both settings, and on the sign-up page, since not getting in is a problem too. No account needed.
- When Deivox stopped by itself, it asks once, the next time it opens. The report knows where it happened: the line for
  the app's own code, and for the engine the place in the library (`Faults.kt` reads Android's crash record). With the
  `engine-symbols` file of the same build that place becomes a line again.
- Everything that goes along can be seen first and left out. File names are cut, since they are the names of songs.
- Without a connection a report waits on the phone and goes out later.
- The owner gets a line in Activity and finds them under Run Deivox, Problems, with "Copy it all".

## A newer version

The owner says so under Run Deivox: version, what's new, link. Everyone with an older one sees a row over the feed until
they close it, and it stays in their settings. The app asks twice a day at most, and only when signed in.

## House rules and privacy

Two pages on the server, `/rules` and `/privacy`, linked in Settings and where people sign up. The takedown page looks
like them now. Written against what the server really does, which found something: deleting an account left song titles,
crew names, battle titles and a few more behind. Now everything a person wrote is cleared, and deleting a single song,
playlist or comment clears its words as well.

## Checked

- The server: 123 tests. One writes the same word everywhere a person can write, deletes the account and searches the
  whole database for it.
- On an emulator the app is brought down for real, once in its C++ and once in its Kotlin. The next time it opens it asks,
  shows where it happened, and after "Not now" doesn't ask again.
- Reports against a server that is away, too busy, too old or says no.
- The server update itself, tried out on a copy of the live database's layout.

## The checks themselves

About one test run in ten got stuck before its first picture. A test closed a song while its mastering was waiting for the
main thread, the test system threw that step away, and the next export waited for its turn forever. The tests now wait until
a closed song has stopped rendering (`LettingGo.kt`); on a phone the main thread goes on, so the app never had this. If tests
hang again, `tools/unit_tests.sh` prints where every thread is, and a commit marked `[quick] [hunt]` starts them over and over.

## Not checked

Nothing of this has run on a phone. A frozen app is read from Android's record as documented, not from a real freeze. Reports,
the version note and the two pages need the new version of the social server, which goes live only with the owner's yes.
Until then reports wait on the phone.

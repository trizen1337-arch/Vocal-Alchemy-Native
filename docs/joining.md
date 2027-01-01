# Joining Deivox: Google, email or a username

January 1, 2027. Joined into Beta 8 from `deepseek/beta8-integration-candidate`, which took it from `deepseek/beta8-registration-recovery`, which ported it from `claude/teens-and-join`, whose joins sit on `release/beta8` at 7312f237. Nothing of it is live.

`/account` on the website, in the app and in the Windows app (which shows the website's) opens with "Join Deivox". Invitation and referral links go straight to the form.

| Way | When it shows | What happens |
| --- | --- | --- |
| Continue with Google | `GET /v1/google` says `enabled`: the Google settings are on the Worker | the sign-in of Beta 8, unchanged. With an account it signs in. Without one it goes on to the form by itself, and "Finish Google sign-in" there makes the account |
| Continue with email | `GET /v1/enrollment` says `email`: something can send mail (`MAIL`, `MAIL_FROM`, `SITE_URL`) | address and birthday, six digits in the mail (15 minutes, ten tries, five mails a day for an address), then the form. The account signs in by email or handle |
| Create a username-based account | always | the form as it was |

Under it "Already a member? Sign in" and "Recover your account", which is the recovery code, as before. Every way makes a recovery code. There is no reset by mail yet.

**The birthday** is asked on every way, and only the age group is kept. **Somebody under 18 who picked Google or email** goes on with a username: where their group is open they are told that Deivox keeps
no email address of theirs and asks for a parent's. By email that happens before anything is sent. By Google the address has reached the server by then; it goes with the rest of that sign-in within ten
minutes, and no account gets it. Where their group isn't open they hear the same as today.

**One way to send:** parents' links and these codes both go through `MAIL`. The teen screens of `claude/teens-and-join` are in the founder test build (`integration/beta8-founder-testing`), off; `release/beta8` has only their migration, see below.

**Migrations, settled on January 1, 2027.** Beta 8 brings both numbers, exactly as `claude/teens-and-join` has them and as the test server has run them: `0050_young_mail_and_chat.sql` and `0051_join_by_email.sql`.
Live stood at 0049. Nothing in Beta 8 writes to what 0050 adds (two columns in the empty table `young_people`, one new table); it goes along so that every database has the same order and the teen update needs no renaming.
Both only add, so Beta 7's and Beta 6's servers go on working with them. They have to be there before this server goes up: the timer that tidies up names the table of 0051. **New migrations start at 0052.**

Left out: Google's "G" on the button. Google's rules want their own drawing of it in their own colors, so that's a picture to add, not to draw.

## Made simpler for Beta 8 (January 1, 2027)
- Whoever was signed in on this device before lands on signing in, not on joining (`session.knownHere`; only that somebody was here is used, no handle is filled in). Deleting the account forgets it.
- "Sign in" on the first screen is a button of its own.
- While joining is open to everybody, the invite code is behind "I have an invite code". With an invitation link, or invite-only, it is there.
- The button says what is still missing, and a birthday is typed (from `claude/teens-and-join` 656b4e0).
- A stage name with a space or a dash typed as a handle is told which characters work and is offered the nearest one, like "Use sots_the_artist".
- The screen with the recovery code has nothing else on it: "Optional Android beta" is only in Settings now.
- One plain sentence for a wrong handle or password.
- `web/test/ways-in-browser.js` walks every way at phone size in both engines.

`youth-checks.yml` runs the joining checks on `claude/beta8-join`; the full run of everything waits for Barvis V3.

**How many mails:** five a day for an address, and all codes together `CODE_MAILS_A_DAY` in 24 hours (a plain variable on the server; 50 where it isn't set or isn't a whole number, 0 sends none). Cloudflare's paid plan includes 3,000 mails a month for the whole account, so 50 a day stays inside that. Past it the page says so and leads to joining with a username.

**After the recovery code or a team's reset code** signing in by email is off, because whoever had the account may know that way in. The screen with the new recovery code says so and offers to turn it on again for the address it names, with the password just typed. It isn't done by itself: only the person can say whether the address is theirs.

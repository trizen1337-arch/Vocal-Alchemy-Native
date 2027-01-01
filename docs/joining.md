# Joining Deivox: Google, email or a username

January 1, 2027. Integrated into `deepseek/beta8-integration-candidate` from `deepseek/beta8-registration-recovery`, which ported it from `claude/teens-and-join`, whose joins sit on `release/beta8` at 7312f237. Nothing of it is live.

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

**One way to send:** these codes go through `MAIL`. The parent-mail and youth-chat changes (and their migration `0050_young_mail_and_chat.sql` on `claude/teens-and-join`) are separate and are not included here.

**Migration `0050_join_by_email.sql`** has to be there before this server goes up. The timer that tidies up names its table.

Left out: Google's "G" on the button. Google's rules want their own drawing of it in their own colors, so that's a picture to add, not to draw.

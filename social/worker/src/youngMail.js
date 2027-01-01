// Writing to a parent, and the codes for joining. Nothing goes out, and no account for under 18 opens, until something
// that sends mail is bound as MAIL, with MAIL_FROM and SITE_URL set (docs/age-access/TURN-ON.md has the ways and what they cost).
// MAIL is Cloudflare's own email binding, or anything with the same send(). docs/age-access/MAIL.md sets it up.

const SITE = /^https:\/\/[^/\s]+$|^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/;
export const mailOn = (env) => typeof env.MAIL?.send === 'function' && !!env.MAIL_FROM && SITE.test(env.SITE_URL || '');

/** All of Deivox's mail goes out here. An answer goes to the contact on the legal pages, not to an address nobody reads. */
export const sendMail = (env, mail) => env.MAIL.send({ from: { email: env.MAIL_FROM, name: 'Deivox' }, ...(env.TAKEDOWN_CONTACT ? { replyTo: env.TAKEDOWN_CONTACT } : {}), ...mail });

/** The key stands after the #, so it never reaches a log on the way. */
export const linkFor = (env, key) => `${env.SITE_URL}/parent#k=${key}`;

export async function writeToParent(env, to, handle, key, again) {
  const text = [
    again ? `Here is a new link for @${handle}'s account on Deivox.` : `Somebody under 18 with the name @${handle} wants to join Deivox, an app for recording and sharing music. They gave this address as their parent's or guardian's.`,
    again ? 'It shows what they may do, and lets you change it, take your yes back or delete the account:' : 'Nothing opens unless you say yes. This page says what they would get and what Deivox keeps:',
    linkFor(env, key),
    'The link works for 7 days. Keep it to yourself: whoever has it can decide for you.',
    "If you don't know who this is, open the link and press \"I'm not their parent\". Deivox won't write to you again.",
  ].join('\n\n');
  await sendMail(env, { to, subject: again ? `Your link for @${handle} on Deivox` : `@${handle} asks for your yes on Deivox`, text });
}

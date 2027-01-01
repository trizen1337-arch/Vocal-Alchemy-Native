// Writing to parents and sending joining codes. Deivox sends no mail until something
// that can send it is bound as MAIL, with MAIL_FROM and SITE_URL set.

const SITE = /^https:\/\/[^/\s]+$|^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/;
export const mailOn = (env) => typeof env.MAIL?.send === 'function' && !!env.MAIL_FROM && SITE.test(env.SITE_URL || '');

/** All of Deivox's mail goes out here. An answer goes to the contact on the legal pages, not to an address nobody reads. */
export const sendMail = (env, mail) => env.MAIL.send({ from: { email: env.MAIL_FROM, name: 'Deivox' }, ...(env.TAKEDOWN_CONTACT ? { replyTo: env.TAKEDOWN_CONTACT } : {}), ...mail });

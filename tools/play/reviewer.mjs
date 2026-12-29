import { randomBytes } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { passwordKey } from '../../web/public/js/password.js';

async function main() {
  const [base, owner, reviewer] = process.argv.slice(2);
  const origin = new URL(base);
  if (origin.protocol !== 'https:' || origin.origin !== base || !/^[a-z0-9_]{3,20}$/i.test(reviewer || '') || !owner) {
    throw new Error('Use an HTTPS origin, owner handle and reviewer handle');
  }
  const [ownerPassword, authenticator] = readFileSync(0, 'utf8').split('\n');
  if (!ownerPassword) throw new Error('Provide the owner password and optional authenticator code over stdin');
  async function call(method, path, body, token) {
    const response = await fetch(origin.origin + path, {
      method, redirect: 'error',
      headers: { 'content-type': 'application/json', ...(token && { authorization: 'Bearer ' + token }) },
      body: JSON.stringify(body),
    });
    const result = await response.json();
    if (!response.ok) throw new Error(`Request failed (${response.status} ${result.error || 'unknown'})`);
    return result;
  }
  const { token } = await call('POST', '/v1/login', {
    handle: owner, key: await passwordKey(owner, ownerPassword), code: authenticator || undefined, device: 'Play reviewer setup',
  });
  try {
    const password = randomBytes(24).toString('base64url');
    const result = await call('PUT', '/v1/admin/play-reviewer/' + encodeURIComponent(reviewer), {
      key: await passwordKey(reviewer, password),
    }, token);
    process.stdout.write(`Handle: ${result.handle}\nPassword: ${password}\n`);
  } finally {
    await call('POST', '/v1/signout', {}, token).catch(() => {
      process.stderr.write('Sign out the Play reviewer setup session in account settings.\n');
    });
  }
}

main().catch(error => {
  process.stderr.write(error.message + '\n');
  process.exitCode = 1;
});

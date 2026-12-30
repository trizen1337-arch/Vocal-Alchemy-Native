const test = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { runInNewContext } = require('node:vm');

test('desktop uses the external Google browser and sends account requests through the session', async () => {
  const opened = [], requests = [], listeners = {};
  let open, route, home;
  const session = {
    protocol: { handle(scheme, handler) { assert.equal(scheme, 'https'); route = handler; } },
    fetch(req, options) {
      assert.equal(options.bypassCustomProtocolHandlers, true);
      requests.push(req);
      return Response.json({ ok: true });
    },
    setPermissionCheckHandler() {}, setPermissionRequestHandler() {},
  };
  const electron = {
    app: { whenReady: () => Promise.resolve(), on() {} },
    session: { defaultSession: session },
    shell: { async openExternal(url) { opened.push(url); } },
    BrowserWindow: class {
      on() {}
      webContents = {
        on(event, handler) { listeners[event] = handler; },
        setWindowOpenHandler(handler) { open = handler; },
        async loadURL(url) { home = new URL(url).origin; },
      };
    },
  };
  runInNewContext(readFileSync(require.resolve('./main.cjs'), 'utf8'), {
    __dirname, URL, process: { platform: 'win32', arch: 'x64', argv: [] },
    require: name => name === 'electron' ? electron : name === 'node:fs' ? { existsSync: () => false } : require(name),
  });
  await new Promise(resolve => setImmediate(resolve));
  const google = 'https://accounts.google.com/o/oauth2/v2/auth?state=local';
  for (const url of [google, 'https://accounts.google.com/', 'https://example.org/']) {
    assert.equal(open({ url }).action, 'deny');
  }
  assert.deepEqual(opened, [google]);
  let blocked = false;
  listeners['will-redirect']({ preventDefault() { blocked = true; } }, google);
  assert.equal(blocked, true);
  for (const path of ['login', 'signup', 'password/claim', 'google/start', 'google/finish', 'signout', 'me']) {
    const req = new Request(home + '/v1/' + path, { method: path === 'me' ? 'GET' : 'POST' });
    await route(req);
    assert.equal(requests.pop(), req);
  }
});

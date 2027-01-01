import sys
f = 'test/ways-in-browser.js'; s = open(f).read()
a = "p.on('pageerror', (e) => errors.push(e.message));"
assert s.count(a) == 1
s = s.replace(a, "p.on('pageerror', (e) => { errors.push(e.message); console.log('WRONG', p.url(), e.message, String(e.stack).split('\\n').slice(0, 6).join(' | ')); }); p.on('requestfailed', (r) => console.log('LOST', p.url(), r.url(), r.failure()?.errorText));")
open(f, 'w').write(s)

#!/usr/bin/env python3
"""What the unit tests' process kept in memory, from the log app/build.gradle.kts asks for.

Live memory that climbs from test to test would be something the app or a test never lets go of.
Live memory that stays level under high peaks is big things read for a moment.
"""
import re, sys
LINE = re.compile(r'\[([\d.]+)s\].*?Pause (\S+(?: \S+)?).*? (\d+)M->(\d+)M\((\d+)M\) ([\d.]+)ms')
rows = [(float(a), k, int(b), int(c), int(d), float(e)) for a, k, b, c, d, e in LINE.findall(open(sys.argv[1]).read())]
if not rows: sys.exit('HEAP no collections in the log')
end, parts = rows[-1][0], 12
print(f'HEAP {len(rows)} collections, {sum(k.startswith("Full") for _, k, *_ in rows)} full, {sum(r[5] for r in rows) / 1000:.1f} s of {end:.0f} s, most used {max(r[2] for r in rows)} MB')
for i in range(parts):
    now = [r for r in rows if i * end / parts <= r[0] <= (i + 1) * end / parts]
    if now: print(f'HEAP until {(i + 1) * end / parts:5.0f} s: least kept {min(r[3] for r in now):5} MB, most used {max(r[2] for r in now):5} MB')

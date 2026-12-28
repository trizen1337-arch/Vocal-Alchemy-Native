#!/usr/bin/env python3
"""What a package is made of: tools/measure/size.py app.apk ... Packed size, and unpacked."""
import sys, zipfile

for path in sys.argv[1:]:
    parts = {}
    for i in zipfile.ZipFile(path).infolist():
        n = i.filename.removeprefix("base/")
        k = ("code" if n.endswith(".dex") else "engine " + n.split("/")[1] if n.startswith("lib/") else "/".join(n.split("/")[:2]) if n.startswith("assets/")
             else "pictures and layouts" if n.startswith("res/") or n.endswith((".arsc", ".pb")) else "the rest")
        a, b = parts.get(k, (0, 0))
        parts[k] = (a + i.compress_size, b + i.file_size)
    print("SIZE", path.split("/")[-1])
    for k, (a, b) in sorted(parts.items(), key=lambda x: -x[1][0]):
        if a > 20_000:
            print(f"SIZE   {a / 1e6:7.2f} MB packed {b / 1e6:7.2f} MB unpacked  {k}")
    print(f"SIZE   {sum(a for a, _ in parts.values()) / 1e6:7.2f} MB packed {sum(b for _, b in parts.values()) / 1e6:7.2f} MB unpacked  all of it")

"""Says in a few lines why each test failed: its message, and where it came from."""
import pathlib
import sys
import xml.etree.ElementTree as ET

for report in sorted(pathlib.Path(sys.argv[1]).rglob("*.xml")):
    root = ET.parse(report).getroot()
    for case in root.iter("testcase"):
        for bad in case.findall("failure") + case.findall("error"):
            print(f"WHY {case.get('classname')}.{case.get('name')}: {(bad.get('message') or '')[:1500]}".replace("\n", " "))
            lines = (bad.text or "").splitlines()
            told = [l.strip() for l in lines if "org.paw" in l or "Caused by" in l or "Suppressed" in l or ("Exception" in l and not l.startswith("\tat"))]
            for l in told[:14]:
                print("WHY    " + l[:260])
    err = root.findtext("system-err") or ""
    # What went wrong behind a test's back, once each.
    seen = set()
    for l in err.splitlines():
        if ("Exception" in l or "Error:" in l) and not l.startswith("\tat") and l not in seen and len(seen) < 25:
            seen.add(l)
            print(f"WHY err {root.get('name')}: {l[:300]}")

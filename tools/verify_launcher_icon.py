"""Verify the actual signed APK includes fallback and adaptive bitmap art.
Resource names are intentionally stable in non-minified alpha builds."""
import sys
import zipfile
with zipfile.ZipFile(sys.argv[1]) as apk:
    names=apk.namelist()
    icon_files=[name for name in names if "va_app_icon" in name and name.endswith(".png")]
    assert len(icon_files) >= 6, icon_files
    for name in icon_files:
        data=apk.read(name)
        assert data.startswith(b"\x89PNG\r\n\x1a\n"), name
        width=int.from_bytes(data[16:20], "big")
        height=int.from_bytes(data[20:24], "big")
        assert width == height and width >= 48, (name,width,height)
        print("Verified launcher bitmap:",name,width,height)

# DX-BUG-PICTURE-001 — Android crop lifecycle

Base: Beta 8 founder integration 21b46d1481898564d0828643e5387c3519386ada (version 0.1.0-beta.8, 34).

Beta 5 reported an inverted clamp in Cutter/detectTransformGestures after minimizing to edit a cover. The rewritten PictureCrop.kt already bounds pan room with maxOf(0f, rotatedSize - sampleSize) and clamps from zero. This removes the exact exception mechanism. The original stack trace is not a reproduction on Beta 8.

Remaining risk: CropPreview divided pointer coordinates by its transient layout dimensions. NaN survives Float.coerceIn and could poison the crop, including the zoom percentage and export matrix. Guard invalid geometry/samples, preserve the prior valid normalized crop, cap computed spans to source, and ignore stale bitmap events. Save snapshots the bitmap and crop; image replacement resets only the new image. A resized extremely narrow decode must have at least one pixel per side. No UI redesign, JPEG changes, deployment or version bump.

Regression coverage: PictureCropTest (including exact float excess 552 / 1080 * 1080 - 552 = 6.1035156E-5, both square frames and banner, invalid pointer values, zoom and turns); PictureCropExportTest (real Bitmap/Matrix/JPEG output for Face, Cover, Banner).

Physical tests still required on Coosea SN512C Android 16 and a second Android phone, in the isolated founder/test build:
- Start a cover crop at 100%; pinch, drag to edges, rotate, background with the editor open and resume; repeat with a finger down/as an external photo editor opens.
- Repeat with an existing avatar and banner, including narrow portrait/landscape pictures; verify preview and saved image match, no blank edges, correct rotation and dimensions.
- Choose another picture after moving/zooming, and return from the picker; verify old events do not move the new centered crop; cancel replacement and verify original crop remains.
- Rotate the device if supported, use split screen or resize and return; ensure the same live crop survives transient layout changes and can save.
- Process death or activity recreation is not persistence-covered by the existing remembered bitmap; do not claim an editor can restore after Android kills the process. Ordinary background/foreground with the composition retained is the scope of this fix.

Do not merge or deploy until checks and phone testing are accepted.

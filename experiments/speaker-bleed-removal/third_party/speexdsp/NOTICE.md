# SpeexDSP provenance

Subset of [xiph/speexdsp](https://github.com/xiph/speexdsp) release [SpeexDSP-1.2.1](https://github.com/xiph/speexdsp/releases/tag/SpeexDSP-1.2.1), signed tag object `e762196693c487249d7061081915c8eaf7511f4f` (GitHub verification valid), immutable commit `1b28a0f61bc31162979e1f26f3981fc3637095c8`.

Uses unmodified MDF acoustic echo canceller (`mdf.c` by Jean-Marc Valin, 2003–2008), FFT wrapper and Ogg Vorbis smallft (Xiphophorus Company 1994–2001), floating point / smallft configuration. No codec, AGC, noise suppression, upstream demo or hardware integration included. The build defines FLOATING_POINT, USE_SMALLFT and empty EXPORT. The fixed-width `include/speex/speexdsp_config_types.h` is generated from the upstream template for C99 stdint types. The original COPYING and per-file copyright and BSD-style licenses are preserved. `speaker_cleanup.cpp`'s CaptureNotch recurrence derives from mdf.c's `filter_dc_notch16`; exact upstream copyright and conditions are retained in its unmodified source and COPYING.

All other experiment sources are GPL-3.0-or-later. If this subset is later included in a distributed APK, include its notices in the shipped license list, preserve its per-file notices and corresponding source. No proprietary audio/assets.

Verified local vendored files against upstream Git blob identifiers before publication:

- `COPYING`: `7d6dc4aabd38f6e184028ff871744ac6b71b63ae`
- `include/speex/speex_echo.h`: `4c1aa5a5f2a43e5aa0eee7148b7bff21cb79d14c`
- `include/speex/speexdsp_types.h`: `4b4a76a474af7f6fdd2f175815529edf951abe74`
- `libspeexdsp/arch.h`: `1cac3d9c89f3c6321e2c7fd26a659023eea65572`
- `libspeexdsp/fftwrap.c`: `4573479d006ce63be67f50e8cfc474380b257388`
- `libspeexdsp/fftwrap.h`: `2c0742559c11f9ab686654a2dc6cacf54bb58dc1`
- `libspeexdsp/math_approx.h`: `596dfdc1b7a51722d379fe74342daf7da704be61`
- `libspeexdsp/mdf.c`: `7b367f9a8803a8273fa98963e93e12721ee15405`
- `libspeexdsp/os_support.h`: `0db31a61df1b497de71585f7ff3df80f6926c841`
- `libspeexdsp/pseudofloat.h`: `ed5ab14b05f44050b755d94dcee31d24a941f221`
- `libspeexdsp/smallft.c`: `82c3b0a4a11decb72f36a52ed2b1ebc7ace975c1`
- `libspeexdsp/smallft.h`: `446e2f65b198462122fa39085f64a4ebf93af90b`

# Vocal Alchemy native alpha: Phase 0
This is a recovery of the isolated Phase 0 source; no Android binary built or tested. Upstream PAW release 0.6.0 (2904d80d609a6bbb3968281fd8f7023a4f6a0cf8) native code is identical to selected main commit a260b6fdebbb6d4346b30d8d49d6baaa6d33153b (saved sequenced beats and stacked-pattern fixes). Original Vocal Alchemy repository remains untouched at 072095c6558c4d4dc6b931862dfebb303b85b443.

App identity: com.vocalalchemy.nativealpha, namespace org.paw.app (JNI intact), versionCode 1, versionName 0.1.0-alpha.1. Separate Documents/VocalAlchemyAlpha folder and provider authority. Keep both prior apps and songs; do not migrate or uninstall. Preserve a dedicated alpha signing key and increment versionCode for updates.

PAW GPL-3.0; built-in effects GPL-3.0-or-later, LADSPA header LGPL-2.1-or-later. Preserve upstream history, LICENSE and notices; audit and include dependency notices and corresponding source before distributing compiled builds. No proprietary code or original Vocal Alchemy code copied.

## Build requirements
Linux x86-64, JDK 17+, SDK platform 36, build-tools 36.0.0, NDK 28.2.13676358, CMake 3.31.5, wrapper Gradle 9.6.1, AGP 9.3.1, Kotlin Compose 2.4.10, Oboe 1.10.0. Android 12+ arm64.
On a standard connected Linux build machine, after accepting SDK licenses:
```sh
sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0" "ndk;28.2.13676358" "cmake;3.31.5"
./gradlew --no-daemon --max-workers=2 :app:assembleDebug :app:testDebugUnitTest
```
Record source SHA, APK SHA-256, app ID and signing certificate using apksigner verify --print-certs. Retain the signing key privately. Do not use a fresh debug key for every release.

## Results
Earlier host check: 73 engine assertions, 129 built-in effects assertions and sampler suite passed; native source unchanged. Cloud Android SDK/NDK/CMake installation verified but Maven Central access was blocked by policy and environment reset before APK built, so Android/JVM tests not verified. Source recreated from pinned upstream without feature changes. No public push or purchase.

## First phone QA (after verified APK)
Install separately without removing PAW or original VA; create disposable song. In landscape, import a short WAV and add it from Takes, record a brief vocal over beat, reopen and verify playback, export/share WAV and play in another app. Verify new folder and original songs untouched. Portrait import bug remains; actual touch-dispatch regression and fix belong in Phase 1. Do not record important sessions in unverified alpha.

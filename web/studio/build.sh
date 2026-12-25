#!/usr/bin/env bash
# Everything the studio is made of, into web/public/studio. Needs a JDK (17 or
# newer), Gradle 8, node, emscripten and a way to Maven Central and Google's
# Maven. Writes nothing outside web/studio/build and web/public/studio.
set -euo pipefail
cd "$(dirname "$0")"
./engine/build.sh
node sync.mjs
node assets.mjs
"${GRADLE:-gradle}" --console=plain compileProductionExecutableKotlinJs skiko
node bundle.mjs

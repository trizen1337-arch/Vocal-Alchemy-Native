#!/usr/bin/env bash
# Signs the bundle for Google Play with the key of com.deivox.
#   VA_ALPHA_SIGNING_BUNDLE=… tools/sign_bundle.sh in.aab out.aab
set -euo pipefail
umask 077
in="$1"; out="$2"; tools="$(cd "$(dirname "$0")" && pwd)"
keydir=$(mktemp -d); trap 'rm -rf "$keydir"' EXIT
"$tools/app_key.sh" open "$keydir"
unset VA_ALPHA_SIGNING_BUNDLE
want=$(openssl x509 -in "${KEYS:-$tools/keys}/com.deivox.pem" -noout -fingerprint -sha256 | cut -d= -f2 | tr -d ':' | tr 'A-F' 'a-f')
cp "$in" "$out"; chmod u+rw "$out"
# Gradle signs it with the test key. Google Play takes one signature, not two.
if unzip -Z1 "$out" | grep -qE '^META-INF/(MANIFEST\.MF|.*\.(SF|RSA|DSA|EC))$'; then zip -qd "$out" 'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/*.DSA' 'META-INF/*.EC' META-INF/MANIFEST.MF; fi
# jarsigner says what is wrong on its ordinary output.
jarsigner -keystore "$keydir/key.p12" -storetype PKCS12 -storepass:file "$keydir/pass.txt" -sigalg SHA256withRSA -digestalg SHA-256 "$out" deivox > "$keydir/said.txt" 2>&1 || { echo "jarsigner stopped:"; tail -5 "$keydir/said.txt"; exit 1; }
jarsigner -verify "$out" > "$keydir/verify.txt" 2>&1 || true
grep -F 'jar verified' "$keydir/verify.txt" || { tail -5 "$keydir/verify.txt"; exit 1; }
unzip -Z1 "$out" | grep -E '^META-INF/.*\.(RSA|DSA|EC)$' > "$keydir/signers.txt"
[ "$(wc -l < "$keydir/signers.txt")" = 1 ] || { echo "More than one signature"; cat "$keydir/signers.txt"; exit 1; }
keytool -printcert -jarfile "$out" > "$keydir/cert.txt" 2>&1
got=$(sed -nE 's/^[[:space:]]*SHA256: ([0-9A-F:]+)$/\1/p' "$keydir/cert.txt" | head -1 | tr -d ':' | tr 'A-F' 'a-f')
[ "$got" = "$want" ] || { echo "Signed with another key: $got"; exit 1; }
echo "Signed by $got"

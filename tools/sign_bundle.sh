#!/usr/bin/env bash
# Signs the bundle for Google Play with the key the app has always had.
#   VA_ALPHA_SIGNING_BUNDLE=… tools/sign_bundle.sh in.aab out.aab
# The key comes in as one secret: its password on the first line, the PKCS12
# file in base64 after it. Neither is ever printed.
set -euo pipefail
umask 077
in="$1"; out="$2"; alias=vocal-alchemy-alpha
want=f133296c255f7dee79a067378a390007854f784d6b6695216215e6a9cb74a7e8
if [ -z "${VA_ALPHA_SIGNING_BUNDLE:-}" ]; then echo "The signing secret isn't here"; exit 1; fi
keydir=$(mktemp -d); trap 'rm -rf "$keydir"' EXIT
printf '%s\n' "$VA_ALPHA_SIGNING_BUNDLE" | sed -n '1p' > "$keydir/pass.txt"
printf '%s\n' "$VA_ALPHA_SIGNING_BUNDLE" | tail -n +2 | base64 --decode > "$keydir/key.p12"
unset VA_ALPHA_SIGNING_BUNDLE
cp "$in" "$out"; chmod u+rw "$out"; ls -la "$out"
# Gradle signs it with the test key. Google Play takes one signature, not two.
zip -qd "$out" 'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/*.DSA' 'META-INF/*.EC' META-INF/MANIFEST.MF || [ $? = 12 ]
if unzip -Z1 "$out" | grep -E '^META-INF/.*\.(SF|RSA|DSA|EC)$'; then echo "The other signature is still there"; exit 1; fi
# jarsigner says what is wrong on its ordinary output.
if ! jarsigner -keystore "$keydir/key.p12" -storetype PKCS12 -storepass:file "$keydir/pass.txt" -sigalg SHA256withRSA -digestalg SHA-256 "$out" "$alias" > "$keydir/said.txt" 2>&1; then
  echo "jarsigner stopped:"; tail -5 "$keydir/said.txt"
  echo "What the key file holds:"; keytool -list -keystore "$keydir/key.p12" -storetype PKCS12 -storepass:file "$keydir/pass.txt" 2>&1 | tail -4 || true
  exit 1
fi
jarsigner -verify "$out" > "$keydir/verify.txt" 2>&1 || true
grep -F 'jar verified' "$keydir/verify.txt" || { tail -5 "$keydir/verify.txt"; exit 1; }
unzip -Z1 "$out" | grep -E '^META-INF/.*\.(RSA|DSA|EC)$' > "$keydir/signers.txt"
[ "$(wc -l < "$keydir/signers.txt")" = 1 ] || { echo "More than one signature"; cat "$keydir/signers.txt"; exit 1; }
keytool -printcert -jarfile "$out" > "$keydir/cert.txt" 2>&1
got=$(sed -nE 's/^[[:space:]]*SHA256: ([0-9A-F:]+)$/\1/p' "$keydir/cert.txt" | head -1 | tr -d ':' | tr 'A-F' 'a-f')
[ "$got" = "${WANT:-$want}" ] || { echo "Signed with another key: $got"; exit 1; }
echo "Signed by $got"

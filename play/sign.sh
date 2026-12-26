#!/usr/bin/env bash
# Signs a bundle for Google Play with the upload key.
#   DEIVOX_PLAY_UPLOAD_KEY=... play/sign.sh unsigned.aab signed.aab
#   play/sign.sh --throwaway unsigned.aab signed.aab
# The secret is two parts: the password on the first line, then the key file
# (PKCS12, alias deivox-upload) in base64. It is never printed, and the files
# made from it are gone when this ends.
# --throwaway makes a key for this one run. Google would turn it away, which is the point.
set -euo pipefail
umask 077
throwaway=no
if [ "${1:-}" = "--throwaway" ]; then throwaway=yes; shift; fi
in=$1; out=$2
dir=$(mktemp -d); trap 'rm -rf "$dir"' EXIT
if [ "$throwaway" = yes ]; then
  head -c 24 /dev/urandom | base64 > "$dir/pass"
  keytool -genkeypair -keystore "$dir/key.p12" -storetype PKCS12 -storepass:file "$dir/pass" -alias deivox-upload \
    -keyalg RSA -keysize 4096 -validity 2 -dname "CN=Deivox trial run" 2> /dev/null
else
  if [ -z "${DEIVOX_PLAY_UPLOAD_KEY:-}" ]; then
    echo "The upload key isn't in GitHub yet (docs/play-beta.md, step 3)." >&2; exit 3
  fi
  printf '%s\n' "$DEIVOX_PLAY_UPLOAD_KEY" | tr -d '\r' | sed -n '1p' > "$dir/pass"
  printf '%s\n' "$DEIVOX_PLAY_UPLOAD_KEY" | tr -d '\r' | tail -n +2 | base64 --decode > "$dir/key.p12"
  unset DEIVOX_PLAY_UPLOAD_KEY
fi
kind=$(keytool -list -v -keystore "$dir/key.p12" -storetype PKCS12 -storepass:file "$dir/pass" -alias deivox-upload 2> /dev/null | grep -i "public key algorithm" || true)
case "$kind" in
  *4096-bit\ RSA*|*3072-bit\ RSA*|*2048-bit\ RSA*) ;;
  *) echo "Google Play takes only an RSA key of 2048 bits or more. This one: ${kind:-could not be opened}" >&2; exit 4 ;;
esac
cp "$in" "$dir/bundle.aab"
jarsigner -keystore "$dir/key.p12" -storetype PKCS12 -storepass:file "$dir/pass" -sigalg SHA256withRSA -digestalg SHA-256 "$dir/bundle.aab" deivox-upload > /dev/null
jarsigner -verify "$dir/bundle.aab" | grep -q "jar verified" || { echo "The signature doesn't hold" >&2; exit 5; }
cp "$dir/bundle.aab" "$out"
echo "Signed: $(basename "$out")"
keytool -printcert -jarfile "$out" 2> /dev/null | grep -E "Owner:|SHA256:" | head -2

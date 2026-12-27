#!/usr/bin/env bash
# The key com.deivox is signed with. Google Play takes only RSA, and the key of
# the alphas is not one, so the new app has its own. It lies in the repository
# locked: only the signing secret on GitHub opens it.
#   VA_ALPHA_SIGNING_BUNDLE=… tools/app_key.sh new          makes it, once
#   VA_ALPHA_SIGNING_BUNDLE=… tools/app_key.sh open <dir>   puts key.p12 and pass.txt into <dir>
# Neither the key nor a password is ever printed.
set -euo pipefail
umask 077
here="${KEYS:-$(cd "$(dirname "$0")" && pwd)/keys}"; locked="$here/com.deivox.p12.gpg"; cert="$here/com.deivox.pem"
[ -n "${VA_ALPHA_SIGNING_BUNDLE:-}" ] || { echo "The signing secret isn't here"; exit 1; }
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
export GNUPGHOME="$work/gnupg"; mkdir -m 700 "$GNUPGHOME"
# All of the secret goes in, the old key itself included, not only its password.
printf 'com.deivox\n%s\n' "$VA_ALPHA_SIGNING_BUNDLE" | sha256sum | cut -c1-64 > "$work/lock.txt"
unset VA_ALPHA_SIGNING_BUNDLE
print() { openssl x509 -in "$1" -noout -fingerprint -sha256 | cut -d= -f2 | tr -d ':' | tr 'A-F' 'a-f'; }
unlock() { # <dir>
  gpg --batch --quiet --pinentry-mode loopback --passphrase-file "$work/lock.txt" --decrypt "$locked" 2> "$work/said.txt" | tar -x -C "$1" || { echo "The key doesn't open with this secret"; exit 1; }
}
case "${1:-}" in
  new)
    [ ! -e "$locked" ] || { echo "There is a key already. It is never made twice"; exit 1; }
    mkdir -p "$here" "$work/new"
    openssl rand -hex 32 > "$work/new/pass.txt"
    keytool -genkeypair -keystore "$work/new/key.p12" -storetype PKCS12 -alias deivox -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 18250 -dname 'CN=Deivox, O=Trizen Studios' -storepass:file "$work/new/pass.txt" > "$work/said.txt" 2>&1 || { tail -3 "$work/said.txt"; exit 1; }
    keytool -exportcert -rfc -keystore "$work/new/key.p12" -storetype PKCS12 -alias deivox -storepass:file "$work/new/pass.txt" > "$cert" 2> /dev/null
    tar -c -C "$work/new" key.p12 pass.txt | gpg --batch --quiet --pinentry-mode loopback --passphrase-file "$work/lock.txt" --symmetric --cipher-algo AES256 --output "$locked"
    chmod 644 "$locked" "$cert"
    # Not made until it opens again.
    mkdir "$work/again"; unlock "$work/again"; cmp "$work/new/key.p12" "$work/again/key.p12"
    echo "Made: $(print "$cert")" ;;
  open)
    dir="${2:?where to}"; mkdir -p "$dir"; unlock "$dir"
    keytool -exportcert -rfc -keystore "$dir/key.p12" -storetype PKCS12 -alias deivox -storepass:file "$dir/pass.txt" > "$work/here.pem" 2> /dev/null
    [ "$(print "$work/here.pem")" = "$(print "$cert")" ] || { echo "This isn't the key of com.deivox"; exit 1; }
    echo "The key of com.deivox: $(print "$cert")" ;;
  *) echo "new or open"; exit 1 ;;
esac

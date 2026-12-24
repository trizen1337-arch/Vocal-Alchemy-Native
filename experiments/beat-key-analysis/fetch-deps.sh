#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Source-only, exact dependencies; never overwrites an existing checkout.
set -euo pipefail
root="${1:?usage: fetch-deps.sh new-dependency-directory}"
mkdir -p "$root"
root="$(cd "$root" && pwd)"
fetch() {
  local name="$1" url="$2" sha="$3"
  if [[ -e "$root/$name" ]]; then
    test "$(git -C "$root/$name" rev-parse HEAD)" = "$sha" || {
      echo "existing dependency has different revision: $name" >&2; exit 1;
    }
    return
  fi
  git init "$root/$name"
  git -C "$root/$name" remote add origin "$url"
  git -C "$root/$name" fetch --depth 1 origin "$sha"
  git -C "$root/$name" checkout --detach FETCH_HEAD
  test "$(git -C "$root/$name" rev-parse HEAD)" = "$sha"
}
fetch aubio https://github.com/aubio/aubio.git 90bd27a23123fcc524c31787c9c8fc0ae4c79378
fetch libkeyfinder https://github.com/mixxxdj/libkeyfinder.git 941e517ebf853c2153a8b9d6efcc0c729199aa0b
fetch fftw-source https://github.com/FFTW/fftw3.git 7184fc796279cfa70e4ba62519ac2938054584e6

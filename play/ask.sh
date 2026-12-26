#!/usr/bin/env bash
# Decides whether a run of "Google Play beta" may send anything. Anything but
# the owner, the right pick, the right words and a tested commit ends in no.
set -euo pipefail
cd "$(dirname "$0")/.."
out=${GITHUB_OUTPUT:-/dev/stdout}
code=$(sed -nE 's/^[[:space:]]*versionCode = ([0-9]+).*/\1/p' app/build.gradle.kts | head -1)
name=$(sed -nE 's/^[[:space:]]*versionName = "([^"]+)".*/\1/p' app/build.gradle.kts | head -1)
[ -n "$code" ] || { echo "No versionCode in app/build.gradle.kts"; exit 1; }
echo "This is Deivox $name, version $code"
if [ "${WHAT:-}" != "Send it to Google Play" ]; then
  echo "Only building and checking. Nothing goes to Google."
  echo "send=no" >> "$out"; echo "track=none" >> "$out"; exit 0
fi
[ "${WHO:-nobody}" = "${OWNER:-}" ] || { echo "Only $OWNER can send Deivox to Google Play."; exit 1; }
if [ "${TYPED:-}" != "SEND DEIVOX $code" ]; then
  echo "Not sent. To send this version, type exactly: SEND DEIVOX $code"; exit 1
fi
case "${TRACK:-}" in internal*) track=internal ;; closed*) track=closed ;; open*) track=open ;; *) echo "No such test: ${TRACK:-}"; exit 1 ;; esac
# The app's own checks have to have passed on this very commit.
if [ -n "${CHECKS_FILE:-}" ]; then checks=$(cat "$CHECKS_FILE")
else checks=$(gh api "repos/$GITHUB_REPOSITORY/commits/$GITHUB_SHA/check-runs?per_page=100" --jq '.check_runs[] | [.name, .status, (.conclusion // "")] | @tsv'); fi
# This workflow's own earlier runs on the commit don't count, or one wrong word would lock it.
checks=$(printf '%s\n' "$checks" | grep -vE $'^(Is it meant|Sign, and send if it is meant|build / bundle)\t' || true)
bad=$(printf '%s\n' "$checks" | awk -F'\t' '$3 == "failure" || $3 == "timed_out" {print $1}' | sort -u | paste -sd, -)
[ -z "$bad" ] || { echo "Not sent. These checks failed on this commit: $bad"; exit 1; }
printf '%s\n' "$checks" | awk -F'\t' '($1 == "build" || $1 == "validate") && $3 == "success" {ok = 1} END {exit !ok}' ||
  { echo "Not sent. The app's own checks (Core loop checks, or Native alpha validation) haven't passed on this commit yet."; exit 1; }
echo "Meant: $name ($code) to the $track test"
echo "send=yes" >> "$out"; echo "track=$track" >> "$out"

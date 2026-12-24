#!/usr/bin/env bash
# Prints the SHA-256 of every release APK; paste the lines into the release notes.
set -e
DIR="${1:-app/build/outputs/apk/release}"
for f in "$DIR"/*.apk; do
  printf "%s  %s\n" "$(sha256sum "$f" | cut -d' ' -f1)" "$(basename "$f")"
done

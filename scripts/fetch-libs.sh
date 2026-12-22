#!/usr/bin/env bash
# One command: download the Termux runtimes and install them into jniLibs.
#
#   ./scripts/fetch-libs.sh                 # both ABIs, everything
#   ./scripts/fetch-libs.sh aarch64         # 64-bit only
#
# Needs: curl, python3, ar, tar (all standard on Linux/macOS/WSL, or in Termux).
set -euo pipefail

REPO="${REPO:-https://packages.termux.dev/apt/termux-main}"
BOOTSTRAP_TAG="${BOOTSTRAP_TAG:-bootstrap-2026.12.20-r1+apt.android-7}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ARCH="${1:-all}"

# every package whose libraries or binaries the runtimes need
PKGS="apache2 apr apr-util pcre2 libexpat php nodejs python libicu libxml2 libsqlite
oniguruma libtidy libxslt libzip libresolv-wrapper capstone c-ares libuuid libandroid-support"

case "$ARCH" in
  aarch64|arm64) ABIS="aarch64" ;;
  arm|armeabi-v7a) ABIS="arm" ;;
  *) ABIS="aarch64 arm" ;;
esac

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/debs" "$WORK/boot"

echo "== downloading packages"
for abi in $ABIS; do
  for pkg in $PKGS; do
    letter="$(printf '%s' "$pkg" | cut -c1)"
    url="$REPO/pool/main/$letter/$pkg/"
    deb="$(curl -fsSL "$url" 2>/dev/null | grep -oE "${pkg}_[^\"<>]*_${abi}\.deb" | sort -V | tail -1 || true)"
    if [ -z "$deb" ]; then
      printf '   - %-20s %s (not found)\n' "$pkg" "$abi"
      continue
    fi
    printf '   + %-20s %s\n' "$pkg" "$abi"
    curl -fsSL -o "$WORK/debs/$deb" "$url$deb"
  done
done

echo "== downloading bootstrap libraries"
for abi in $ABIS; do
  zip="bootstrap-$abi.zip"
  curl -fsSL -o "$WORK/boot/$zip" \
    "https://github.com/termux/termux-packages/releases/download/$BOOTSTRAP_TAG/$zip" \
    && printf '   + %s\n' "$zip" || printf '   - %s (skipped)\n' "$zip"
done

echo "== installing into jniLibs"
python3 "$ROOT/scripts/install-termux-libs.py" \
  --debs "$WORK/debs" --bootstrap "$WORK/boot" --out "$ROOT/app/src/main/jniLibs"

echo
echo "Done. Build with: ./gradlew assembleDebug"

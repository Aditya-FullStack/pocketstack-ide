#!/usr/bin/env bash
# Fetch the Android ARM binaries PocketStack needs and drop them into jniLibs.
#
# Run this on a normal machine (Linux/macOS/WSL) or inside Termux - it needs access to
# packages.termux.dev, which some sandboxes block.
#
#   ./scripts/fetch-libs.sh                # both ABIs, everything
#   ./scripts/fetch-libs.sh aarch64        # one ABI
#   ./scripts/fetch-libs.sh aarch64 apache php   # selected runtimes
#
# Requires: curl, dpkg-deb (or ar+tar), unzip, and optionally patchelf.
set -euo pipefail

REPO_BASE="${REPO_BASE:-https://packages.termux.dev/apt/termux-main}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JNI="$ROOT/app/src/main/jniLibs"
ASSETS="$ROOT/app/src/main/assets"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

ARCH="${1:-all}"
shift || true
RUNTIMES=("$@")
if [ ${#RUNTIMES[@]} -eq 0 ]; then RUNTIMES=(apache php node python); fi

have() { command -v "$1" >/dev/null 2>&1; }
extract_deb() { # $1 deb, $2 outdir
  if have dpkg-deb; then dpkg-deb -x "$1" "$2"; else
    mkdir -p "$2" && (cd "$2" && ar x "$1" && tar xf data.tar.* && rm -f data.tar.* control.tar.* debian-binary)
  fi
}

fetch_pkg() { # $1 abi, $2 package name -> prints extracted dir
  local abi="$1" pkg="$2" dir="$WORK/$abi/$pkg"
  if [ -d "$dir" ]; then echo "$dir"; return; fi
  mkdir -p "$dir"
  local pool url
  # Termux keeps debs in a flat pool per architecture
  url="$REPO_BASE/pool/main/${pkg:0:1}/$pkg/"
  local listing
  listing="$(curl -fsSL "$url" || true)"
  local deb
  deb="$(echo "$listing" | grep -oE "${pkg}_[^\"]*_${abi}\.deb" | sort -V | tail -1 || true)"
  if [ -z "$deb" ]; then
    echo "  ! $pkg not found for $abi" >&2
    echo "$dir"; return
  fi
  echo "  ↓ $pkg ($abi)" >&2
  curl -fsSL -o "$WORK/$abi/$pkg.deb" "$url$deb"
  extract_deb "$WORK/$abi/$pkg.deb" "$dir"
  echo "$dir"
}

PREFIX="data/data/com.termux/files/usr"

copy_lib() { # $1 src, $2 abi
  local src="$1" abi="$2" base
  base="$(basename "$src")"
  # Android only extracts files named lib*.so from jniLibs, so versioned sonames are
  # renamed and their DT_SONAME patched when patchelf is available.
  case "$base" in
    *.so)  cp -f "$src" "$JNI/$abi/$base" ;;
    *.so.*)
      local short="${base%%.so.*}.so"
      if have patchelf; then
        cp -f "$src" "$JNI/$abi/$short"
        patchelf --set-soname "$short" "$JNI/$abi/$short" 2>/dev/null || true
      else
        echo "  ! keeping $base as-is (install patchelf to normalise versioned sonames)" >&2
        cp -f "$src" "$JNI/$abi/$base" || true
      fi
      ;;
  esac
}

install_runtime() { # $1 abi, $2 runtime
  local abi="$1" rt="$2" d
  case "$rt" in
    apache)
      for p in apache2 apr apr-util pcre2 libexpat; do
        d="$(fetch_pkg "$abi" "$p")"
        [ -d "$d/$PREFIX" ] || continue
        case "$p" in
          apache2)
            [ -f "$d/$PREFIX/bin/httpd" ] && cp -f "$d/$PREFIX/bin/httpd" "$JNI/$abi/libhttpd.so"
            for m in "$d/$PREFIX"/libexec/apache2/*.so; do
              [ -e "$m" ] || continue
              cp -f "$m" "$JNI/$abi/libmod_$(basename "${m%.so}").so"
            done ;;
          apr)       cp -f "$d/$PREFIX"/lib/libapr-1.so* "$JNI/$abi/" 2>/dev/null || true ;;
          apr-util)  cp -f "$d/$PREFIX"/lib/libaprutil-1.so* "$JNI/$abi/" 2>/dev/null || true ;;
          pcre2)     cp -f "$d/$PREFIX"/lib/libpcre2-8.so* "$JNI/$abi/" 2>/dev/null || true ;;
          libexpat)  cp -f "$d/$PREFIX"/lib/libexpat.so* "$JNI/$abi/" 2>/dev/null || true ;;
        esac
      done ;;
    php)
      d="$(fetch_pkg "$abi" php)"
      [ -d "$d/$PREFIX" ] || return 0
      [ -f "$d/$PREFIX/bin/php-fpm" ] && cp -f "$d/$PREFIX/bin/php-fpm" "$JNI/$abi/libphp-fpm.so"
      mkdir -p "$ASSETS/php"
      cp -f "$d/$PREFIX/lib/php.ini-production" "$ASSETS/php/php.ini-production" 2>/dev/null || true ;;
    node)
      d="$(fetch_pkg "$abi" nodejs)"
      [ -d "$d/$PREFIX" ] || return 0
      [ -f "$d/$PREFIX/bin/node" ] && cp -f "$d/$PREFIX/bin/node" "$JNI/$abi/libnode.so" ;;
    python)
      d="$(fetch_pkg "$abi" python)"
      [ -d "$d/$PREFIX" ] || return 0
      [ -f "$d/$PREFIX/bin/python3" ] && cp -f "$d/$PREFIX/bin/python3" "$JNI/$abi/libpython.so"
      if [ -d "$d/$PREFIX/lib/python3.12" ]; then
        (cd "$d/$PREFIX/lib" && zip -qr "$ASSETS/python_stdlib.zip" python3.12 \
            -x "*/test/*" "*/__pycache__/*" "*/site-packages/*")
      fi ;;
  esac
}

ABIS=()
case "$ARCH" in
  aarch64|all) ABIS+=("aarch64") ;;
esac
case "$ARCH" in
  arm|armeabi-v7a|all) ABIS+=("arm") ;;
esac
case "$ARCH" in
  x86_64) ABIS+=("x86_64") ;;
esac

for abi in "${ABIS[@]}"; do
  out_abi="arm64-v8a"; [ "$abi" = "arm" ] && out_abi="armeabi-v7a"
  [ "$abi" = "x86_64" ] && out_abi="x86_64"
  mkdir -p "$JNI/$out_abi"
  echo "== $abi -> jniLibs/$out_abi"
  for rt in "${RUNTIMES[@]}"; do install_runtime "$abi" "$rt"; done
done

# shared libraries every runtime needs
for abi in "${ABIS[@]}"; do
  out_abi="arm64-v8a"; [ "$abi" = "arm" ] && out_abi="armeabi-v7a"
  d="$(fetch_pkg "$abi" libandroid-support)"
  [ -d "$d/$PREFIX" ] && for f in "$d/$PREFIX"/lib/lib*.so*; do copy_lib "$f" "$out_abi"; done
done

echo
echo "Done. Files placed:"
ls -1 "$JNI"/arm64-v8a 2>/dev/null | head -30
echo
echo "Next: ./gradlew assembleDebug, then open the app -> project -> ⋮ -> Runtime health."

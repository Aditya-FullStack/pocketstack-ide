# Where to get the native libraries

The app is pure Java. Everything that makes PHP/Node/Python run is a cross-compiled ARM binary
you drop into `app/src/main/jniLibs/<abi>/`. This page is the shopping list, with the realistic
source for each.

## Quick check inside the app

Open a project → **⋮ → Runtime health**. It lists every expected file, marks it present or
missing, and links to the sources below.

## Sources, in order of least effort

### 1. Termux packages (prebuilt, fastest path)

Termux publishes ARM64 and ARMv7 builds of exactly what this app needs.

```bash
# on a Linux box, pull the .deb files without installing them
apt-get download httpd apr apr-util libandroid-glob  # or use the Termux apt repo directly
# then unpack and rename:
dpkg-deb -x httpd_*.deb out/
cp out/data/data/com.termux/files/usr/bin/httpd app/src/main/jniLibs/arm64-v8a/libhttpd.so
```

- packages: https://github.com/termux/termux-packages
- caveat: Termux binaries expect `$PREFIX=/data/data/com.termux/files/usr` for their default
  paths and `TERMUX_PREFIX`. Either patch that prefix or always pass absolute paths in the
  generated config — `HttpdConfigWriter` already writes absolute paths everywhere.

### 2. Build with the Android NDK (most control)

- Apache httpd: https://httpd.apache.org/download.cgi
- APR / APR-util: https://apr.apache.org/download.cgi
- PCRE2: https://github.com/PCRE2Project/pcre2
- Expat: https://github.com/libexpat/libexpat
- PHP: https://www.php.net/downloads (build `sapi/fpm`)
- CPython: https://github.com/python/cpython (see `Android/README.rst`)
- Node.js: https://github.com/nodejs-mobile/nodejs-mobile

Full configure lines, file names and strip steps: `docs/SETUP_BINARIES.md`.

### 3. Ready-made builds

- Node for Android: https://github.com/nodejs-mobile/nodejs-mobile/releases
- Python standalone builds (desktop ABIs; useful for the stdlib zip):
  https://github.com/astral-sh/python-build-standalone
- Apache + PHP Android bundles exist in the "web server for Android" open-source scene; check
  the licence before shipping them.

## What goes where

```
app/src/main/jniLibs/arm64-v8a/   64-bit binaries (required)
app/src/main/jniLibs/armeabi-v7a/ 32-bit binaries (optional, see its README)
app/src/main/assets/              python_stdlib.zip, template.apk, eruda.min.js, favicon.ico
```

Executables must be named `lib<name>.so` — Android only sets the executable bit on files in
`nativeLibraryDir`, and since Android 10 that is the only place `exec` and `dlopen` are allowed.

## Licences you must carry

| Component | Licence |
|---|---|
| Apache httpd, APR, APR-util | Apache License 2.0 |
| PCRE2 | BSD-3-Clause |
| Expat | MIT |
| PHP | PHP License 3.01 |
| Node.js | MIT + OpenSSL exception |
| CPython | PSF License |
| eruda | MIT |

Ship their licence texts and a `NOTICE` file inside the exported APK.

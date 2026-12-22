# Native binaries (armeabi-v7a, 32-bit)

Same file names as `../arm64-v8a/`, built for 32-bit ARM:

| File | What it is |
|---|---|
| libhttpd.so, libapr-1.so, libaprutil-1.so, libpcre2-8.so, libexpat.so | Apache httpd 2.4 stack |
| libmod_*.so | Apache modules (prefork, dir, mime, authz_core, rewrite, proxy, proxy_http, proxy_fcgi) |
| libphp-fpm.so | php-fpm 8.x |
| libnode.so | Node.js |
| libpython.so | CPython |

Build flags for 32-bit: `--host=armv7a-linux-androideabi26` with the NDK
(`armv7a-linux-androideabi26-clang`). Everything else in `docs/SETUP_BINARIES.md` applies.

Notes

- 32-bit Android is limited to ~3 GB of address space per process, so PHP/Node on armeabi-v7a
  are noticeably tighter than on arm64. Prefer arm64 when the device supports it.
- `gradle.properties` / `app/build.gradle` already include `armeabi-v7a` in `abiFilters`; if you
  ship without the 32-bit binaries, remove it there or the APK will advertise support it does
  not have.
- Node.js 18+ has no official 32-bit Android build; nodejs-mobile is your realistic option.

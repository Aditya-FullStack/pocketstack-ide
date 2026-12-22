# Apache modules

Prefer shipping modules as `libmod_<name>.so` in `app/src/main/jniLibs/arm64-v8a/`
(Android extracts those to `nativeLibraryDir`, where `dlopen` is permitted).

Files placed in this folder are copied to `filesDir/apache_modules/` on first launch and used
only as a fallback. On Android 10+ (API 29) `dlopen` from `filesDir` is blocked, so the
fallback mostly matters for API 26-28.

Expected names (as libmod_*.so in jniLibs):

- libmod_mpm_prefork.so
- libmod_authz_core.so
- libmod_dir.so
- libmod_mime.so
- libmod_rewrite.so
- libmod_proxy.so
- libmod_proxy_http.so   (Node.js / Python projects)
- libmod_proxy_fcgi.so   (PHP projects)

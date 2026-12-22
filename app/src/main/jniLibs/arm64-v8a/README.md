# Native binaries (arm64-v8a)

Everything the runtimes need is shipped here as a `lib*.so` file. Android's package manager
extracts these into `nativeLibraryDir` with the executable bit set, which is the only
directory where Android 10+ still allows `exec` and `dlopen`.

Required files:

| File               | What it is                                      |
|--------------------|-------------------------------------------------|
| libhttpd.so        | Apache httpd 2.4 ARM64 binary                   |
| libapr-1.so        | Apache Portable Runtime                          |
| libaprutil-1.so    | APR utility library                              |
| libpcre2-8.so      | PCRE2 (httpd + rewrite)                          |
| libexpat.so        | Expat XML parser                                 |
| libssl.so          | OpenSSL (only if your build needs TLS)           |
| libcrypto.so       | OpenSSL                                          |
| libphp-fpm.so      | php-fpm 8.x ARM64 binary                         |
| libnode.so         | Node.js ARM64 binary                             |
| libpython.so       | CPython 3.11 ARM64 interpreter                   |
| libmod_*.so        | Apache modules listed in ../../assets/apache_modules |

Nothing here is committed - these are large, and licensing depends on your build.
See docs/SETUP_BINARIES.md for how to produce each one.

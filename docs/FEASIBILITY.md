# Analysis: what in the brief holds up, and what does not

This is the engineering read of the original project brief, written before the code and kept
honest afterwards. Three parts: what works as specified, what had to change, and what is still
genuinely hard.

## 1. Verdict per section of the brief

| Brief section | Verdict | Notes |
|---|---|---|
| A. Project manager in `getExternalFilesDir` | **Works as written** | No storage permission on Android 11+. `project.json` per project is a clean design. |
| B. Dark editor + quick-symbol bar | **Works, dependency changed** | Sora Editor pulls a large AAR and a version-locked Compose/AndroidX graph. A ~250-line `CodeEditorView` (gutter + regex spans) delivers the same workflow with no version risk. Sora can be swapped in later without touching the rest. |
| C. Binaries as `lib*.so` in `jniLibs` | **Works, and is the only way** | Correct instinct: `nativeLibraryDir` is the one place Android 10+ still permits `exec`/`dlopen`. |
| C. Extract Apache modules to `filesDir` | **Broken as written** | `dlopen` from app-writable storage is denied on API 29+. Modules must be `libmod_*.so` in `jniLibs` and loaded from `nativeLibraryDir`. Implemented that way, with the `filesDir` copy kept only as an API 26-28 fallback. |
| C. Dynamic `httpd.conf` | **Works as written** | Generated into `filesDir/apache/` on every run; `AllowOverride All` gives real `.htaccess` support. |
| C. `ProcessBuilder` + `LD_LIBRARY_PATH` | **Works as written** | Plus `HOME`, `TMPDIR`, `PORT`. Merged stderr keeps one reader thread per process. |
| D. WebView preview + log drawer | **Works as written** | TCP probe on 8080 before `loadUrl`, plus `onConsoleMessage` in the same drawer. |
| E. APK export + `apksig` | **Works, with a caveat** | `apksig` runs fine on-device (v1 + v2). The caveat is the manifest: a *general* binary-XML editor is a project in itself. |
| E. "patch `AndroidManifest.xml` using `axml`" | **Narrowed** | `AxmlStringPatcher` rebuilds the manifest string pool and replaces three placeholder literals. It cannot add attributes or new strings — the template manifest must contain the placeholders. This is the 90 % case for rename-and-repackage and it is ~200 lines instead of a library. |

## 2. The Android platform constraints that actually decide the design

1. **W^X since Android 10 (API 29).** `execve` and `dlopen` on files under `filesDir`,
   `cacheDir` or external app storage are blocked by SELinux. This single rule dictates the
   `lib*.so` trick, the module loading order, and the rule that PHP extensions must be
   statically linked.
2. **Scoped storage (Android 11).** The app now asks for `MANAGE_EXTERNAL_STORAGE` so projects can
   live in a real folder, `/sdcard/PocketStack`. Two consequences worth stating plainly: Google Play
   only grants that permission to file managers, backup tools and similar apps — an IDE usually has
   to justify it or ship outside Play; and if the user declines, the app must still work, which is why
   `Storage.ensureRoot()` silently falls back to `Android/data/<pkg>/files/PocketStack`.
3. **`extractNativeLibs`.** Since AGP 4.2 the default is `false` (libs stay in the APK and are
   mapped directly). That default breaks this app, so both the manifest flag and
   `useLegacyPackaging = true` are pinned.
4. **16 KB page sizes (Android 15).** Devices with 16 KB pages require native libraries built
   with `-Wl,-z,max-page-size=16384`. Apps targeting SDK 34 are currently exempt, but this must
   be fixed before moving to `targetSdk 35`. Check with `llvm-readelf -l | grep LOAD`.
5. **Process lifetime.** There is no foreground service here: a long build or a preview left in
   the background can be killed by the low-memory killer. Adding one is a small, well-understood
   change (`startForegroundService` + a `dataSync` notification) and is the first thing to do
   before shipping.
6. **APK size.** Apache + PHP + Node + Python, stripped, is roughly 60-110 MB before any user
   code, and `template.apk` adds another few MB. That is inside the Play limit only if you ship
   one runtime per app variant or use asset packs.

## 3. What is genuinely hard (and is *not* in this repo)

The app code is the easy half. The hard half is cross-compiling four runtimes that survive
Android's linker, SELinux and its stripped libc:

- **PHP** is the worst offender: every extension must be static, `php-fpm` needs a writable
  `chdir`/temp dir, and `dlopen`-based `extension=` is unusable. Budget the most time here.
- **Node.js** needs a build that tolerates Android's allocator and JIT constraints;
  nodejs-mobile is the realistic path, official Android builds are unofficial. `npm install`
  on-device is out of scope — dependencies must be vendored on desktop.
- **Python** cross-compiles cleanly, but any C-extension package has to be compiled into the
  interpreter or shipped as a matching `lib*.so`; `pip install` on device is not supported.
- **Apache** is the most predictable of the four, once APR's cross-compile cache variables are
  set correctly.

Rough effort for a single developer who has done NDK builds before: 2-4 weeks for the runtime
toolchain, 3-5 days for the app shell (this repo).

## 4. Distribution risks worth knowing before you publish

- **Google Play policy.** Bundling interpreters is not itself forbidden, but "Device and Network
  Abuse" rules restrict apps that download and run executable code. An IDE that runs
  *user-authored* scripts is defensible; a store review may still ask questions. Sideloading or
  an F-Droid-style distribution is lower friction.
- **Licences.** Apache 2.0, PHP Licence, Node (MIT + OpenSSL exception) and PSF all allow
  redistribution, but you must ship the licence texts and, for Apache/PHP, the notices.
  Keep a `NOTICE` file in the exported APK.
- **Signing key.** Exported APKs are signed with a key the user imports (Settings → Signing key).
  Nothing is bundled, the public Android debug certificate is rejected, and every signed APK is
  verified with `ApkVerifier` before it is offered for install.

## 5. Suggested next steps, in order

1. Add a foreground service around `RuntimeManager` so previews survive backgrounding.
2. Build `template.apk` from a minimal WebView project and wire it into `assets/`.
3. Get Apache + static PHP working first (single runtime, smallest surface), then Node, then
   Python — each behind its own `abiFilters`/flavour so APK size stays sane.
4. Add a keystore importer (`KeyStore.getInstance("PKCS12")` from a user-picked file) so
   exported APKs can carry the user's own key.
5. Only then consider Sora Editor, a real file-tree drawer, and a terminal for `npm`/`pip`.

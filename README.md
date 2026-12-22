# PocketStack

A HopWeb-style mobile IDE for Android: write HTML/CSS/JS, PHP, Node.js or Python on the phone,
run it against a local Apache instance, preview it in a WebView, and export a standalone,
signed APK without leaving the device.

This repository is a complete Android Studio project (Java, Gradle 8.5, AGP 8.2.2,
`compileSdk 34`, `minSdk 26`, arm64-v8a).

> **Status.** Verified: `./gradlew assembleDebug` builds `app-debug.apk` (5.8 MB) on AGP 8.2.2 / Gradle 8.5 / JDK 17.
> The native runtime binaries (Apache, php-fpm, Node, Python) and `template.apk` are *not*
> committed: they are large, architecture-specific artefacts you build once.
> See [docs/SETUP_BINARIES.md](docs/SETUP_BINARIES.md) and the honest risk list in
> [docs/FEASIBILITY.md](docs/FEASIBILITY.md).

## What is in the box

| Screen / class | Job |
|---|---|
| `MainActivity` + `ProjectAdapter` | Project list, create from template, rename, delete |
| `EditorActivity` + `CodeEditorView` | Dark editor, line-number gutter, regex syntax highlighting, file strip, quick-symbol bar |
| `RuntimeManager` | Starts/stops Apache + php-fpm / Node / Python, streams stdout/stderr into a ring-buffer log |
| `HttpdConfigWriter` | Generates a fresh `httpd.conf`, `php-fpm.conf` and `php.ini` for every run |
| `PreviewActivity` | Full-screen WebView on `127.0.0.1:8080` with a collapsible live console |
| `ApkExporter` + `AxmlStringPatcher` | Injects the project into `template.apk`, renames package/label/version in the binary manifest, signs with `apksig` |

## Build

```bash
# JDK 17 and an Android SDK with platform 34 + build-tools 34.0.0 are required
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew assembleDebug
```

The debug APK lands in `app/build/outputs/apk/debug/app-debug.apk`.

## Run a project on the device

1. Tap **+**, pick a runtime, name the project.
2. Edit files; **Run** starts the runtime and opens the preview at `http://127.0.0.1:8080/`.
3. **Console** in the preview shows Apache, php-fpm, Node and Python output plus JS console messages.
4. **Export APK** writes a signed APK to `Android/data/com.pocketstack.ide/files/Exports/`
   (and copies it to `Download/`) and opens the package installer.

## How the runtimes are wired

```
                 ┌──────────────────────────── Android app ────────────────────────────┐
  Editor ────────► project dir (getExternalFilesDir/Projects/<name>)                   │
                 │        ▲                                                            │
                 │        │ DocumentRoot                                               │
                 │   libhttpd.so :8080 ──► static files (HTML/CSS/JS)                  │
                 │        │  ├── *.php ── proxy:fcgi ──► libphp-fpm.so :9000            │
                 │        │  └── /     ── proxy:http ──► libnode.so :3000               │
                 │        │                        └──► libpython.so :5000              │
                 └────────┴────────────────────────────────────────────────────────────┘
                          WebView preview  ◄── http://127.0.0.1:8080/
```

Every binary is shipped as a `lib*.so` inside `jniLibs/arm64-v8a` so Android extracts it into
`nativeLibraryDir`, the only place `exec`/`dlopen` still work on Android 10+.
`LD_LIBRARY_PATH` points there so Apache finds APR, PCRE2 and its modules.

## Documentation

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — component-by-component walkthrough
- [docs/SETUP_BINARIES.md](docs/SETUP_BINARIES.md) — building and placing the `.so` binaries, modules, `template.apk`
- [docs/BUILD_AND_APKTOOL.md](docs/BUILD_AND_APKTOOL.md) — compiling with Gradle, signing, and what apktool can/cannot do
- [docs/FEASIBILITY.md](docs/FEASIBILITY.md) — analysis: what in the original brief works, what had to change, and why

## Licence

App code: MIT. Bundled Apache/PHP/Node/Python binaries keep their own licences — you are
responsible for complying with them when you redistribute a built APK.

# PocketWeb IDE <sup>BETA</sup>

A HopWeb-style mobile IDE for Android: write HTML/CSS/JS, PHP, Node.js or Python on the phone,
run it against a local Apache instance, preview it in a WebView, and export a standalone,
signed APK without leaving the device.

This repository is a complete Android Studio project (Java, Gradle 8.5, AGP 8.2.2,
`compileSdk 34`, `minSdk 26`, arm64-v8a + armeabi-v7a).

> **Status.** Verified: `./gradlew assembleDebug` builds `app-debug.apk` on AGP 8.2.2 / Gradle 8.5 / JDK 17.
> Current release: **v2026.12.08** (versionCode `20261208`). Versioning scheme and history live in
> [CHANGELOG.md](CHANGELOG.md).
> The native runtime binaries (Apache, php-fpm, Node, Python) and `template.apk` are *not*
> committed: they are large, architecture-specific artefacts you build once.
> See [docs/SETUP_BINARIES.md](docs/SETUP_BINARIES.md) and the honest risk list in
> [docs/FEASIBILITY.md](docs/FEASIBILITY.md).

## Features

**Structure**
- Nine packages (`.project`, `.files`, `.editor`, `.runtime`, `.preview`, `.export`, `.settings`,
  `.update`, `.storage`) — see [docs/MODULES.md](docs/MODULES.md)

**File browser (the screen you land on)**
- **Preview Site** card: one tap starts the server and opens the preview; shows `Running on <port>`
  when up, tap again to stop
- Server runs in a **foreground service** — it keeps serving when you leave the app, with a
  notification and a Stop action
- **Project settings**: rename, entry file, app port; **Duplicate project** from the list
- Sort by name / newest / size, refresh, and a Publish card
- File list with folder/file icons, timestamps and sizes, tap to open, long-press to rename,
  delete or copy the path
- Search across the project, new file/folder, import from the device, share the project path
- Real 16×16 `favicon.ico` written into every new project

**Projects**
- One folder per project in **`/sdcard/PocketWeb`** — visible in any file manager, USB, or `adb pull`
- Storage access is requested on first launch (`MANAGE_EXTERNAL_STORAGE` on Android 11+); if you decline,
  the app falls back to `Android/data/com.pocketstack.ide/files/PocketStack` and keeps working
- **Project names are unique** — creating or renaming to an existing name is rejected inline, not silently suffixed
- Templates for HTML/CSS/JS, PHP, Node.js and Python; rename and delete from a long-press menu

**Editor**
- Top bar: undo, redo, save, ⋮ menu (Format, Jump To Line, Find & Replace, Document, Close,
  Close Others, Close All), caret position `line:col`
- Multiple open files as tabs with per-tab close
- **Pinch to zoom** the code (double-tap toggles 13sp/19sp), remembered between sessions
- Bottom function bar: `Func` (more symbols), ↵, `<` `>` `{` `}` `[` `]` `(` `)` and ▶ run
- Line-number gutter, syntax highlighting for HTML/CSS/JS/PHP/Python/JSON, `.htaccess`
- **Find and replace**: match count, previous/next with wrap-around, replace one, replace all, all matches highlighted
- Undo / redo, word wrap toggle, font size +/-, both remembered between sessions
- File strip with the active file highlighted, long-press a chip to rename or delete
- Status bar: line, column, language, line count, font size, wrap state; unsaved changes marked with a dot
- Quick-symbol bar docked above the keyboard (`Tab`, `<`, `>`, `"`, `{`, `$`, …)

**Settings (gear icon on the project list)**
- Theme: System / Light / Dark, applied instantly and remembered
- **Server port** and **PHP (FastCGI) port**, editable and validated (1024-65535, must differ)
- The server binds `0.0.0.0:<port>` so the same site is reachable from the phone and from any
  device on the same Wi-Fi; the console logs the LAN URL
- Update check against GitHub releases, plus the storage path and version
- On startup the app checks for a newer release, then offers **Download & install**: it downloads
  the release APK, validates it (same package, higher versionCode) and opens the installer

**Look and feel**
- Light and dark palettes (day/night resources), BETA badge in the toolbar
- List items animate in, the FAB springs in, screens slide in, rows have ripples
- Swipe a project card left or right to delete it

**Run and export**
- Java HTTP server on `0.0.0.0:47438` (configurable): static files, PHP through a persistent
  `php-cgi -b 127.0.0.1:9000` FastCGI worker, Node (3000) and Python (5000) proxied
- WebView preview with a live console drawer (server, runtimes, JS console)
- **Bundled eruda devtools**: the "Eruda" button in the preview injects a full in-page console
  (Elements, Network, Sources) from `assets/eruda.min.js` — works offline
- On-device APK export with `apksig` v1+v2 signing and installer hand-off
- Builds are signed with the **NJ** key (`keystore/nj-release.jks`); APKs exported from inside the
  app are signed with a debug key bundled in the app (`assets/export-debug.p12`) — re-sign them with
  `apksigner` if you need your own key
- Release builds run **R8**: shrinking, obfuscation, class repackaging, resource shrinking

## What is in the box

| Screen / class | Job |
|---|---|
| `MainActivity` + `ProjectAdapter` | Project list, storage permission gate, create from template, rename, delete |
| `Storage` | `/sdcard/PocketWeb` resolution with a permission-aware fallback |
| `Settings` / `SettingsActivity` | Theme, editor engine, server + PHP ports, PHP version/memory, PHP error log, update check |
| `UpdateChecker` | GitHub releases lookup, semver compare, graceful failure |
| `EditorActivity` + `CodeEditorView` | Dark editor, line-number gutter, regex syntax highlighting, file strip, quick-symbol bar |
| `RuntimeManager` | Starts/stops the Java server + php-cgi / Node / Python, streams output into a ring-buffer log |
| `HttpdConfigWriter` | Writes `php.ini` into `PocketWeb/config` |
| `PreviewActivity` | Full-screen WebView on `127.0.0.1:<server port>` with a collapsible live console |
| `ApkExporter` + `AxmlStringPatcher` | Injects the project into `template.apk`, renames package/label/version in the binary manifest, signs with `apksig` |

## Native runtimes in one command

```bash
./scripts/fetch-libs.sh          # Apache, PHP, Node, Python -> jniLibs (aarch64 + arm)
./gradlew assembleDebug
```

See [docs/LIBRARIES.md](docs/LIBRARIES.md) for what each package gives you and the licences.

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
- [docs/LIBRARIES.md](docs/LIBRARIES.md) — where to get every native library, with licences
- [CHANGELOG.md](CHANGELOG.md) — release notes; old releases are never deleted
- [docs/MODULES.md](docs/MODULES.md) — package map and how to split into Gradle modules
- [docs/BUILD_AND_APKTOOL.md](docs/BUILD_AND_APKTOOL.md) — compiling with Gradle, signing, and what apktool can/cannot do
- [docs/FEASIBILITY.md](docs/FEASIBILITY.md) — analysis: what in the original brief works, what had to change, and why

## Licence

Apache License 2.0 — see [LICENSE](LICENSE). Bundled Apache/PHP/Node/Python binaries keep their
own licences (Apache 2.0, PHP 3.01, MIT, PSF); see [docs/LIBRARIES.md](docs/LIBRARIES.md) for the
full table, and ship their notices when you redistribute a built APK.

## PHP extensions

The bundled `php-cgi` (Termux PHP 8.5) has these compiled in:

`curl`, `openssl`, `mbstring`, `sqlite3`, `pdo_sqlite`, `mysqli`, `pdo_mysql`, `zip`, `intl`,
`exif`, `fileinfo`, `xml`, `dom`, `bcmath`, `iconv`, `session`, `tokenizer`, `calendar`, `ffi`,
`opcache` — plus everything built into PHP 8 (`json`, `filter`, `ctype`, `hash`, `pcre`, ...).

Not available: `gd`, `sodium`. SQLite runs on the device; MySQL/MariaDB can only be used as a
client to a remote server.

## Checking a download

Every release lists the APKs. To verify one against the source:

```bash
sha256sum pocketweb-<version>-arm64.apk
```

The same value is printed in the release notes for that version.

## Android 12 and newer

Android can stop child processes (PHP, Node, Python) a few minutes after you leave the app — the
"phantom process killer". The app runs a foreground service and shows a reminder on first launch:

1. Settings → Developer options
2. Turn on **Disable child process restrictions**

Your files are never affected; reopening the app and pressing run starts the runtime again.

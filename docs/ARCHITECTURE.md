# Architecture

## 1. Storage model

```
getExternalFilesDir(null)/Projects/<project-name>/
├── project.json          { name, type, entryFile, port }
├── index.html / index.php / server.js / app.py
└── ... user files
```

`getExternalFilesDir` is app-specific external storage: no `MANAGE_EXTERNAL_STORAGE`, no
`READ/WRITE` permission prompts on Android 11+, and the user can still reach the files over USB
or a file manager.

`project.json` is the single source of truth for how a project runs. `ProjectStore` reads it,
`EditorActivity` rewrites it on rename.

## 2. Runtime manager

`RuntimeManager` is a process supervisor, not a service. It holds a `LinkedHashMap<String,
Process>` and, per project type, launches:

| Type | Processes | Port |
|---|---|---|
| `html` | `libhttpd.so` | 8080 |
| `php` | `libphp-fpm.so` then `libhttpd.so` | 9000 / 8080 |
| `node` | `libnode.so` then `libhttpd.so` | 3000 / 8080 |
| `python` | `libpython.so` then `libhttpd.so` | 5000 / 8080 |

Environment for every child: `LD_LIBRARY_PATH=nativeLibraryDir`, `HOME=filesDir`,
`TMPDIR=filesDir/tmp`, `PORT=<project port>`, `PATH=nativeLibraryDir:/system/bin`.

Readiness is a TCP connect probe (`waitForPort`), not a sleep: 8 s for php-fpm, 12 s for
Node/Python, 15 s for Apache. If Apache never accepts, the start fails loudly and every child
is killed with `destroyForcibly()`.

stdout and stderr are merged (`redirectErrorStream`) and pumped line-by-line into a
ring buffer of 800 lines. `PreviewActivity` registers a `LogSink` to mirror it into the drawer;
the drawer also shows `WebChromeClient.onConsoleMessage` from the page.

## 3. Generated Apache configuration

`HttpdConfigWriter.build()` regenerates the whole config on every run — nothing in
`httpd.conf` is user-editable state, so a bad edit can never wedge the app.

- `ServerRoot`, `PidFile`, `ErrorLog`, `DefaultRuntimeDir` → `filesDir/apache/`
- `Listen 127.0.0.1:8080` (loopback only — nothing is exposed to the network)
- `DocumentRoot` → the active project, `AllowOverride All` so `.htaccess` works
- modules loaded from `nativeLibraryDir` first, `filesDir/apache_modules` second
- PHP: `<FilesMatch "\.php$">` → `SetHandler proxy:fcgi://127.0.0.1:9000`
- Node/Python: `ProxyPass "/" "http://127.0.0.1:<port>/"` + `ProxyPassReverse`
- prefork tuned for a phone: 2 start servers, 8 max workers

## 4. Editor

`CodeEditorView` is an `AppCompatEditText` that:

- draws a line-number gutter in `onDraw`, offset by `getScrollY()` so numbers track the scroll
- applies `ForegroundColorSpan`s from a handful of compiled regexes (block comments, line
  comments, strings, keywords, numbers, HTML tags), debounced 160 ms after typing
- exposes `insertAtCursor()` for the quick-symbol bar (`Tab` inserts four spaces)

Highlighting is span-based, so it never mutates the text and cannot fight the IME.

## 5. APK export pipeline

1. Copy `assets/template.apk` to the cache (once).
2. Stream every template entry into a new zip, skipping `META-INF/` (stale signatures) and
   `assets/www/` (stale project). `STORED` entries stay stored, with recomputed CRC, so
   `resources.arsc` keeps the alignment Android 11+ expects.
3. `AxmlStringPatcher` rebuilds the manifest string pool, replacing the placeholder literals
   `POCKETSTACK_PKG`, `POCKETSTACK_APP_NAME`, `POCKETSTACK_VERSION`.
4. Add `assets/www/<relative path>` for every project file.
5. Sign with `com.android.apksig` (v1 + v2) using the key the user imported in Settings, then
   verify the result with `ApkVerifier` before handing the file back.
6. Write to `getExternalFilesDir/Exports/<name>.apk`, best-effort copy into `Download/`, then
   launch the installer through a `FileProvider` URI.

### Why the string pool, not a full AXML editor

Attribute *values* that are strings live in one pool, and element chunks reference them by
index. Replacing contents in place keeps every index valid, so no element, attribute or
resource map has to be touched. The limitation is deliberate: the patcher cannot add or remove
strings, so the template manifest must already contain the three placeholder literals.

## 6. Threading

- All `Process` work happens on explicit `new Thread(...)` workers; nothing blocks the main thread.
- `RuntimeManager.log()` is callable from any thread (synchronised list + copy-on-write sink list).
- UI updates are posted with `runOnUiThread`.

## 7. Deliberate deviations from the brief

| Brief said | Built as | Why |
|---|---|---|
| Sora Editor (`io.github.Rosemoe.sora-editor`) | `CodeEditorView` (own, ~250 lines) | One less large dependency to keep in sync with AGP; the brief allows "or a styled monospace editor with line numbers and syntax highlighting". Swapping Sora in later only touches `EditorActivity` + `activity_editor.xml`. |
| Extract Apache modules to `filesDir/apache_modules` | Load from `nativeLibraryDir` first | `dlopen` of files in app data is blocked on API 29+. The brief's plan silently fails on modern devices. |
| Patch `AndroidManifest.xml` with an AXML editor | `AxmlStringPatcher` (string-pool rebuild) | Self-contained, no extra dependency, and safe because we only replace equal-position strings. |

# Modules

The app is split into nine packages under `com.pocketstack.ide`. Each one has a single job and
talks to the others only through small public APIs, so a runtime or a screen can be replaced
without touching the rest.

| Package | Classes | Responsibility |
|---|---|---|
| `com.pocketstack.ide` | `MainActivity`, `ProjectAdapter`, `PocketStackApp` | App shell: project list, storage gate, update prompt, theme bootstrap |
| `.storage` | `Storage` | Resolves `/sdcard/PocketStack`, permission checks, fallback root |
| `.settings` | `Settings`, `SettingsActivity` | Theme mode, Apache/PHP ports, prefs persistence, settings screen |
| `.update` | `UpdateChecker` | GitHub releases lookup + semver compare + failure handling |
| `.project` | `Project`, `ProjectStore`, `Templates` | Project model, `project.json`, CRUD, starter templates, favicon |
| `.files` | `FileBrowserActivity`, `FileAdapter`, `FileEntry` | File browser UI: listing, search, new/rename/delete, import, share, publish |
| `.editor` | `EditorActivity`, `CodeEditorView` | Tabs, zoomable code view, find/replace, format, jump-to-line, function bar |
| `.runtime` | `RuntimeManager`, `HttpdConfigWriter`, `AssetInstaller` | Process supervisor, generated `httpd.conf`/`php-fpm.conf`, asset extraction |
| `.preview` | `PreviewActivity`, `ErudaInjector` | WebView preview, live console drawer, bundled eruda devtools |
| `.export` | `ApkExporter`, `AxmlStringPatcher` | On-device APK build, manifest string-pool patch, `apksig` signing |

## Dependency direction

```
MainActivity ──► files ──► editor ──► runtime ──► preview
     │              │                     │
     │              └──► export ◄─────────┘
     ├──► settings ──► storage
     └──► update
```

Nothing points back at the UI layer, so `runtime`, `export` and `project` could move into a
library module unchanged.

## Adding a module

1. New package under `com.pocketstack.ide`.
2. Keep the public surface to one or two classes; everything else package-private.
3. If it needs the `R` class or `BuildConfig`, import them from the root package
   (`import com.pocketstack.ide.R;`) — that is the only cross-package coupling the build forces.

## Splitting into real Gradle modules

The packages are already shaped for it. To make them physical modules:

```groovy
// settings.gradle
include ':app', ':core', ':runtime', ':editor', ':export'
```

Move `storage`, `settings`, `project`, `update` into `:core`; `runtime` and `preview` into
`:runtime`; `editor` + `files` into `:editor`; `export` into `:export`. Then `:app` depends on the
rest. The only changes needed are `implementation project(':core')` lines and moving `res/`
folders — no code changes, because there are no circular references.

# Settings, ports and the update check

## Theme

`Settings.themeMode()` stores `0 = system`, `1 = light`, `2 = dark` and calls
`AppCompatDelegate.setDefaultNightMode()`. `PocketStackApp` applies it in `Application.onCreate`,
so the very first frame is already in the right palette. Colours come from two resource sets:

```
res/values/colors.xml         light palette
res/values-night/colors.xml   dark palette
```

Every layout reads `@color/...`, so nothing else has to know about the mode. The code editor keeps
its dark background in both modes on purpose — that is what editors look like.

## Ports

| Setting | Default | Where it is used |
|---|---|---|
| Apache port | 8080 | `Listen 0.0.0.0:<port>` in the generated `httpd.conf`, the preview URL, the readiness probe |
| PHP (php-fpm) port | 9000 | `listen = 127.0.0.1:<port>` in `php-fpm.conf` and `SetHandler proxy:fcgi://127.0.0.1:<port>` |

Values are validated on save: 1024-65535 and the two must differ. Changing a port takes effect the
next time a server starts (the app says so in a toast).

**`0.0.0.0` matters.** The brief asked for `0.0.0.0:<port>`, and that is what `HttpdConfigWriter`
writes: the phone serves on loopback *and* on its Wi-Fi address, so
`http://<phone-ip>:8080` works from a laptop. `RuntimeManager` logs that LAN URL after startup.
If you would rather not expose the server to the network, change that one line in
`HttpdConfigWriter.build()` back to `127.0.0.1`.

## Update check

`UpdateChecker` calls:

```
GET https://api.github.com/repos/<OWNER>/<REPO>/releases/latest
```

and compares `tag_name` with `BuildConfig.VERSION_NAME` using a dotted numeric compare
(`1.2.10 > 1.2.9`). It runs:

- **on startup** (`MainActivity.checkForUpdatesOnStart`) — prompts once per process if a newer
  release exists, silent on failure;
- **from Settings** — same call, but errors and "you are up to date" are shown.

The repository is a placeholder (`OWNER = "Aditya-FullStack"`, `REPO = "pocketstack-ide"`). Until a
release exists, GitHub answers `404` and the app says *"No releases published yet"* — it never
claims an update it did not see. To make it live:

1. Create the repository and publish a release with tag `v1.1.0`.
2. Nothing else — the constants already point there. If the repo moves, edit the two constants in
   `UpdateChecker`.

Unauthenticated GitHub API calls are limited to 60 per hour per IP; that is plenty for a startup
check, but do not call it in a loop.

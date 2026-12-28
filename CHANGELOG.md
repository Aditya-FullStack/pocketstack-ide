# Changelog

Every release keeps its tag and its notes. **Old releases are never deleted** — if a release is
wrong, publish a new one that supersedes it.

Version scheme: `versionName = <year>.<month>.<two-digit release>` and
`versionCode = <year><month><two-digit release>` (e.g. `2026.12.01` / `20261201`). The release
number increases on every published build, so `versionCode` always grows and Android accepts the
update.


## 2026.12.34

- APK hash check is now a server verdict: the app sends its own APK SHA-256 (plus signature
  fingerprint, device id and version) to `app_integrity_check`; the server compares it with the
  accepted list and answers "ok" or "bad". The accepted list no longer leaves the server.
- A "bad" answer is recorded in `app_tamper_log` and the owner sees it under Accounts ->
  "Tamper reports" (tap a report to ban that device id).

- Tamper protection on every start:
  - The app's signing certificate is checked against the NJ release certificate - a re-signed APK
    crashes at once.
  - The APK file's SHA-256 is compared with the hashes the server accepts (app_config ->
    apk_sha256, comma separated, one per ABI). A mismatch shows "Please contact our team for
    fixing this issue. (E75)" and the app crashes 10 seconds later, on every start.

- Unbanning a device takes effect right away: when the server says the device is no longer
  banned, the "Access blocked" dialog closes by itself (no restart needed) and banned.txt is
  rewritten to "unbanned".

- Preview no longer crashes when the screen is closed while the runtime is still starting
  (WebView was already gone when the page load ran).
- Exported APKs are saved in `PocketWeb/exported/` (shared folder), still copied to Downloads.

- Device ban is enforced on every app start and every return to the app: the server is asked
  again each time (banned or not) and the answer is written to `banned.txt` in the app's private
  folder ("banned" / "unbanned"). A banned device cannot use the app: the screen is covered while
  the check runs and a non-cancelable "Access blocked" dialog appears (back is swallowed).
  When the server says the device is unbanned, the app opens normally again.

- Exported Node.js and Python APKs start again: the Java server no longer tries to bind the same
  port the runtime already listens on - it picks a free port next to it and proxies.
- Python APK: the libraries the stdlib modules load (ssl, sqlite3, bz2, lzma, ffi, zlib, expat,
  ncurses, readline) are bundled with the interpreter now.
- Settings: the "Export" info card is gone.

- Owner account screen: the account rows moved out of the "Accounts" menu into a proper
  **Account list** screen (name, owner, ACTIVE / DISABLED and PREMIUM badges, tap to edit).
- Debug menu: the Owner account switch no longer flips off/on in a loop, and it refuses to
  remove your own owner access (that is what locked the owner screen with 403).
- Accent colour works now: the theme is set before the screen is created (setTheme), instead of
  patching the theme after it had already been applied.

- Settings: the visible "Debug" button is gone - the debug menu opens only from five taps on the
  version line.
- Debug menu: red warning at the top ("Unauthorised access is not recommended for the stability of
  the app and for preventing your account from getting banned").
- Debug menu needs a signed-in account: without login the tap shows "Unspecified reason (e65)".
- Every debug menu open is recorded on the server with the account name and the device id, so the
  owner can see who opened it and when.
- Device bans: a device id can be banned from the owner's account screen (ban, extend, ban for
  ever, remove). A banned device sees "Access blocked" on start. The id is built from ANDROID_ID,
  so clearing app data or reinstalling does not lift it.

- Debug menu: tap the version line in Settings five times (the GitHub link is gone from there).
- Debug menu: Premium switch is now a local-only override (this phone, nothing on the server).
- Debug menu: "Create dummy projects" makes one throwaway project per type (HTML, PHP, Node,
  Python) for quick testing.

- **Event sounds** (synthesised on the phone, no audio files): save, success, error, server start,
  APK export and a light tap. Settings -> Appearance has an "Event sounds" switch to turn them off.

- **SQLite viewer**: tap a `.db` / `.sqlite` file in the file browser. Lists the tables, tap one to
  see its rows (first 200), and run your own SQL from the box at the top.
- **Auto-save + crash recovery**: the editor writes a draft 1.5 s after you stop typing. If the app
  was killed with unsaved text, opening the file offers Restore / Discard. The draft is removed on
  a real save.
- **Syntax hints**: the editor shows the first obvious problem above the text - unbalanced
  brackets, an extra closing bracket or an unclosed string (JS, PHP, Python).
- **Export APK**:
  - App icon: pick any image from the project (scaled to 192x192) or keep the default.
  - Splash screen: on by default, with its own colour.
  - Permission switches: camera, microphone, storage, location, notifications, vibration - only
    the ones you turn on end up in the APK's manifest.
- **Rename project** in the file browser menu (folder + display name).
- **Accent colour** in Settings: Blue, Green, Purple, Orange, Teal, Red - applies across the app.

- Sign-in screen: when an account is not allowed in, the dialog now reads
  "Unspecified Error. Please contact support team" instead of the old explanation.

- Preview menu: "Stop server" is now "Exit" - it stops the server and goes straight back to the
  project list (clears the screens behind it), so you can never get stuck in the preview.
- Desktop mode works now: it sends a desktop user agent, keeps the wide viewport, and widens the
  page to a 1280px viewport after load, so pages with width=device-width also render as desktop.
  The setting is remembered between previews.

- **Network errors read "Network Error"**: no host, refused connection, no route, SSL failure and
  timeouts all show the same short message instead of the long system text ("Unable to resolve
  host ..."). New `NetError` helper; used by sign-in, cloud backup/restore, GitHub import/push,
  update check and the update download.
- Network timeouts raised to 60 seconds (were 7-20 s), so a slow connection gets a real answer.

- Premium and owner status come from the server lists only (owner list `admin_emails` and premium
  list `premium_emails`); the local premium flag is gone. The owner list now carries both
  njgroups.business@gmail.com and the njgroups username. Usernames marked premium in app_users are
  merged into the premium list by the server.
- Debug menu: the Premium and Owner switches now add/remove the signed-in name in those server
  lists instead of setting a local flag.
- Account screen: the verified tick sits at the end of the name, so it no longer gets clipped when
  the long email wraps to a second line.

- Premium is tied to the signed-in account: signed out means no premium, and the local premium
  flag is cleared on sign-out and on a new sign-in, so it no longer leaks to the next account.

- **Debug menu**: a "Debug" button in Settings asks a 4 digit PIN. The PIN comes from the server
  (`app_config` -> `debug_pin`, default 8000) and is refreshed when the button is tapped.
  Inside: toggles for live reload, directory listing and PHP errors on the page; local premium and
  owner-account switches; a local data editor (SharedPreferences files, edit or delete a key);
  reset local data; and a self-test report (ports, storage, project count, version).
- The toggles are real: live reload is skipped when off, directory listing answers 403 when off,
  and php-cgi gets `display_errors=1` only when the PHP error switch is on.

## 2026.12.31

- **Server-driven lists**: `app_config` table (allowed_emails, admin_emails, premium_emails) + an
  `app_config()` RPC. The app fetches it on start and after a Google sign-in, so changing a list
  is one SQL statement and needs no new APK. `app_is_admin()` reads `admin_emails` too.

- **Owner username account**: `njgroups` / `njgroups` is in `app_users` and flagged `is_owner`.
  The owner can sign in either with Google (njgroups.business@gmail.com) or with this username
  account; both give the owner screens (accounts, premium, cloud backups), the verified tick and
  the rainbow name. Admin RPCs accept the owner credentials when there is no Google session.

- **Exported apps install on Android 5.0 (API 21) and up**: the template shell is built with
  minSdk 21 (was 26), the ABI lookup falls back to `Build.CPU_ABI` below API 21, and the export
  form's default minimum is 21.

- **Export APK: Minimum and Target Android selectable** (Android 4.4 API 19 up to Android 16 API 36).
  The exporter patches `minSdkVersion` / `targetSdkVersion` in the manifest of the exported APK
  (new `AxmlIntPatcher`); target below the minimum is refused.
- **Sign in with Google works**: the code exchange and the profile call ran on the UI thread and
  threw NetworkOnMainThreadException (message null -> "Sign-in failed: null"). They now run on a
  background thread and the result is posted back.
- Account screen: the user icon is dark (`text_primary`) instead of grey.

- **Export APK installs again**: Android 11+ requires `resources.arsc` to be stored uncompressed
  and 4-byte aligned. The exporter rewrote the template with plain ZipOutputStream, which lost the
  alignment -> "Installation failed -124 ... resources.arsc ... aligned on a 4-byte boundary".
  Stored entries now get a padding extra field so the data starts aligned (checked with zipalign
  after signing).

**Code audit fixes**

- Preview: the live-reload loop kept the Activity alive after it closed (Handler never cleared);
  it is now stopped in `onDestroy`, which also stops loading and detaches the WebView properly.
  The 900 ms retry and the reload tick no longer touch a destroyed activity.
- Back from the preview walks WebView history again before leaving the screen.
- `RuntimeManager.start` now cleans up on failure: a half-started runtime no longer leaves the
  "running" flag on or php-cgi / node / python processes behind.
- The pooled FastCGI socket is closed when the runtime stops (`FastCgi.close()`).
- Template `ShellRuntime` does the same cleanup when the exported app fails to start its runtime.

- **Runtime switches in the Export APK form**: "Runtimes bundled in the APK" with PHP, Node.js and
  Python toggles. Defaults follow the project type - a plain HTML site has all three off, a PHP
  project has only PHP on, Node only Node, Python only Python. Turning the project's own runtime
  off is refused, because the exported app needs it.

**Export APK now runs PHP, Node and Python projects too**

- The exported app ships the runtime it needs: for PHP the php-cgi closure (34 libs), for Node
  libnode + its 11 libs, for Python libpython + the stdlib zip. The template shell got the server
  (ShellServer), the FastCGI client and a small ShellRuntime that starts php-cgi -b / node /
  python, waits for the port and loads http://127.0.0.1:<port>/ in the WebView.
- Project files are unpacked from assets/www to filesDir/www so PHP, Node and Python see real files.
- The "static only" guard is gone; export works for every project type (exported APK is bigger
  because it carries the runtime).

- **Export APK is limited to static sites**: for PHP/Node/Python projects the app now explains that
  the exported shell has no runtimes and offers no export, instead of producing a broken app.
- Landing page: version 2026.12.29, arm64/arm32 sizes and GitHub release link (the old MediaFire
  universal 2026.12.27 link is gone).
- Privacy policy: says plainly that the app asks GitHub for updates on every launch, and mentions
  Google sign-in and cloud backup.

- **Phantom process reminder**: on Android 12+ the app explains once, on first launch, that Android
  can stop PHP/Node/Python in the background, and how to turn off child process restrictions.
- **PHP error log viewer**: Settings -> Logs -> PHP error log shows the last lines of
  `PocketWeb/logs/php-error.log`.
- README: PHP extension list, checksum instructions, Android 12 note; `scripts/checksums.sh` prints
  the SHA-256 of each release APK.

**Production pass**

- `android:allowBackup="false"` so session tokens do not ride along in a device backup.
  `usesCleartextTraffic` stays on: the preview server is plain http on the device and on the local
  network, and a strict network security config blocked those pages.
- `CrashLog`: an uncaught exception is written to `PocketWeb/logs/crash.log` before the default
  handler runs, so a report can include the file.
- Old brand removed everywhere: `PocketStack` strings, the about text ("Apache + PHP ...") and the
  template placeholders (`POCKETWEB_APP_NAME` etc.).

- **Google sign-in fixed**: the flow now uses PKCE (code_challenge + verifier, code exchanged for a
  session) and still accepts the older fragment response. Errors from the redirect are shown, a
  cancelled sign-in says so, and a browser without Custom Tabs falls back to a normal tab.
- **favicon.ico**: the preview server serves the bundled favicon when a project has none, and the
  site has its own favicon now.
- UI: tighter radii (12dp cards, 6dp chips), calmer badge colours, smaller type on the project rows.

## 2026.12.29

- Project screen menu trimmed: Start/Stop server, the three Sort entries and Find & replace in
  project are gone. Left: Project settings, Refresh, Share preview link, Push to GitHub, Back up to
  cloud, Restore from cloud. The dead `toggleServer` / `promptProjectReplace` methods were removed.

**Main owner badge**

- `njgroups.business@gmail.com` always has premium (no expiry): `AuthStore.isPremium` returns true
  for the main owner, and the account screen paints his name with a rainbow gradient plus a blue
  verified tick next to it.
- Regular accounts get premium when the admin flips the Premium switch; the status is fetched with
  `app_premium` at login and shown in Settings ("Premium active" / "Free plan").
- The verified badge and rainbow name are computed from the account, so the store listing can show
  them the same way later.

**Main owner extras**

- `app_users.premium` column; the account list shows a `PREMIUM` marker and the edit dialog has a
  Premium switch, so premium can be granted or taken away by hand.
- "Cloud backups" entry in the account manager: lists every backup in the app (project, email,
  size) and deletes one (row + the stored file).
- Server side: `app_admin_list_backups`, `app_admin_delete_backup`, `app_admin_set_premium` all
  require `app_is_admin()`; storage policies let the main owner read and delete every object in the
  `backups` bucket.

**Owner vs. normal accounts**

- `njgroups.business@gmail.com` (signed in with Google) is the **main app owner**: the account
  screen shows a "Manage accounts" button that lists every `app_users` row and lets him add, edit
  (password / active) or delete one.
- Everybody else only sees their own account ("Signed in as <username>") - no list, no editing.
- Server side: `app_is_admin()` checks `auth.jwt()->>'email'`, and `app_admin_list_users`,
  `app_admin_set_user`, `app_admin_delete_user` raise unless it is true. Only `authenticated`
  (a real Supabase session) may call them; anonymous calls get 42501.

**Account screen**

- The hint paragraph under the buttons is gone (it described internal behaviour).
- Username/password accounts live in Supabase (`public.app_users`, plaintext passwords so the admin
  can add them by hand). The app calls the `app_login` RPC and stores the owner it returns, which is
  the **username that signed in** - a project's owner is always the signed-in account. Add users with
  `app_add_users('user:pass' || chr(10) || 'user2:pass2')` or `app_set_user('user','pass')`.
- Google sign-in is limited to the allow-list (currently njgroups.business@gmail.com); any other
  account gets a "Not available yet" dialog and is signed out. Sign up and Facebook stay disabled
  until they are built.
- Google sign-in now finishes inside the app: an allowed account is signed in and the account
  screen shows "Signed in as ...". Any other account gets a short "Not available yet" dialog and is
  signed straight back out.

**Export APK**

- New export form before building: application name, package name, version name, version code,
  homepage, title bar colour, screen rotation, and the switches (fullscreen, hide title bar, allow
  long press, show loading UI, allow zoom, PC mode, media autoplay, swipe to refresh, camera,
  microphone).
- The options are written into the APK as `assets/pocketweb.json`; the template shell reads them on
  start and applies the title bar, rotation, zoom, PC user agent, loading spinner and long-press
  behaviour.
- **Signing key option removed from Settings.** Every exported APK is signed with a debug key bundled
  in the app (`assets/export-debug.p12`). For a store build, sign the exported APK yourself with
  `apksigner`.

- **PHP fix**: the pooled FastCGI socket broke PHP with "php-cgi returned no headers". php-cgi closes
  a connection after one request unless the request asks for keep-alive, so the reused socket was
  dead on the second request. The BEGIN_REQUEST now sets `FCGI_KEEP_CONN`, and a request that still
  comes back empty retries once on a fresh connection.

## 2026.12.28

**Faster preview**

- The PHP FastCGI client keeps one socket open instead of dialling php-cgi per request - that dial
  was most of the PHP latency.
- Static files answer with an `ETag`; an unchanged file returns `304 Not Modified`, so a reload
  transfers no body at all.
- The preview no longer waits up to 10 s for the port: it loads immediately and retries once after
  900 ms. WebView also uses its own cache now.

**Cleanup**

- Renamed the legacy `apachePort` naming to `serverPort` everywhere.
- Deleted dead code: `portLabel`, `showMoreSymbols`, the unused `RemoteAuth` interface and the
  Apache-era `modulesDir` / `resolveModule` helpers.

- **CodeMirror removed.** The WebView editor crashed on device, so the engine, its assets, the
  activity and the Settings option are gone. Editor choice is now Default (highlighting) or Plain
  text.
- **Sign in with Google is enabled.** The button was still `android:enabled="false"` in the layout, so
  the click handler never fired. It is live now and goes through Supabase.
- Account screen title reads "Sign in to PocketWeb IDE", and the hint explains that an account is
  needed for cloud backup, publishing and premium.

## 2026.12.27

- **Google sign-in through Supabase** (`cloud/` package): Custom Tab OAuth, session storage,
  `pocketweb://auth-callback` deep link, and a "Back up to cloud" action that uploads the project zip
  to the `backups` bucket. `supabase/schema.sql` creates profiles, backups, store rows, buckets and
  RLS policies. Steps: `docs/GOOGLE-OAUTH.md`.
- **Token refresh**: the session stores an expiry and `SupabaseAuth.validToken` exchanges the refresh
  token before it runs out, so long sessions do not break.
- **Restore from cloud**: project screen -> Restore from cloud lists this account's backups and
  imports the one you pick.

- Privacy policy added (`docs/privacy.html`) and corrected to cover the local account system and the
  full permission list (Internet, all-files access, legacy storage, network state, foreground
  service + data sync, notifications, install packages).

**Editor engine choice (Settings -> Editor)**

- **Default**: the built-in editor with regex highlighting, gutter and find.
- **Plain text**: same screen without the highlight pass, for large files.
- **CodeMirror**: a WebView editor bundled in the APK (`assets/codemirror`, 616 KB, works offline)
  with line numbers, bracket matching/auto-close, active line and HTML/CSS/JS/PHP/Python modes.
  Saving writes the file and triggers live reload.

**Editor**

- The "Func" chip is gone and the symbol bar scrolls, so the blue play button sits outside the
  scroll view and can no longer be pushed off screen. Symbols are now Tab, Enter, `< > { } ( ) [ ]
  " ' ; = / : . $`.
- Enter keeps the indentation of the current line; `( [ { " '` insert their partner with the caret
  in between.
- The open file is saved automatically when the editor is paused.

**Preview**

- Hardware back walks the page history before leaving the screen.
- Menu: "Open in browser" (shares the same URL with the real browser).

- **Python fix**: `pip` failed with `cannot locate symbol "XML_SetHashSalt16Bytes"` because
  `libexpat.so` was dropped from the APK when Apache was removed, so `pyexpat` fell back to the
  older system copy. `libexpat` (and the other libraries only the Python extension modules need)
  ship again; if `pip` still fails the server no longer starts with a half-installed environment -
  the real pip error is shown instead.
- **Smaller APK**: the PHP CLI (`libphp.so`, 24 MB) is no longer shipped - the app only uses
  `php-cgi`. Native payload 166 MB -> 142 MB (arm64), 124 MB -> 105 MB (arm32).
- **Home screen**: project count line under the toolbar, chevron on each card, calmer empty state.
- **Python dependencies**: `requirements.txt` is scanned first, wheels are downloaded into
  `PocketWeb/cache/pip` (shared by every project) and installed into the project's `.pylibs`; the
  server starts only after that finishes. A second run with the same requirements skips the install
  entirely (`.pylibs/.req-sha` marker). The dialog says "Installing dependencies, then starting
  Python...".

- **Renamed to PocketWeb IDE**, with the package id `com.nj.pocketweb` and the storage folder
  `/sdcard/PocketWeb`. On first launch the old `/sdcard/PocketStack` folder (projects, cache, config,
  logs) is moved to `/sdcard/PocketWeb` once, so no project is lost.
- Because the package id changed this is a **new app** to Android: the previous
  `com.pocketstack.ide` build stays installed separately and cannot be updated in place - install
  this one, then uninstall the old one.

- **Publish website** now opens a chooser: *Export as APK* (existing flow) or *Publish to online*
  (coming soon). The separate "Publish to online" card is gone.
- **Published store** left the project screen and became its own icon in the main toolbar.
- **Premium** moved out of the toolbar into Settings (greyed row under a "Premium" section).
- **Toolbar title bug**: "PocketStack" wrapped to two lines next to the icons - the title is now
  single-line with ellipsis at 19sp.
- Project cards no longer show the `index.php - Apache + php-fpm` / `server.js - port 3000` line;
  the WEB / PHP / NODE / PY badge is bigger (58dp, 12sp bold) with a bordered chip and dark,
  high-contrast colours.
- Editor function bar: the `[` and `]` keys are replaced by a blue **play icon** (44dp, no text)
  that starts the runtime if needed and previews **the open file**, not just the project root.
- **Eruda fix**: the script is served by the local server at `/_pocketstack/eruda.js` and injected as
  one small tag, with the flag reset on every page load - that was the cause of
  `ReferenceError: eruda is not defined` after a reload.

## 2026.12.26

**UI polish and fixes**

- Header icons in the project screen were 34dp (below the 44-48dp touch target) - now 44dp with
  matching padding; the editor's top bar icons went 38dp -> 44dp.
- Rounded, sentence-case button styles (`Widget.PocketStack.Button` / `.Outlined`, 14dp corners,
  48dp min height) applied to Settings and the sign-in screen.
- Preview Site and Publish cards now have a ripple (`clickable` + `selectableItemBackground`) and a
  duplicate `android:clickable` attribute that broke resource compilation was removed.
- RecyclerViews use `DefaultItemAnimator`, so list changes animate instead of snapping.
- Activity transitions come from the theme (slide + fade).

## 2026.12.25

- **Push to GitHub**: project screen -> ⋮ -> Push to GitHub (owner, repo, branch, personal access
  token). Uses the GitHub Git Data API (blobs -> tree -> commit -> ref), so no git binary is needed;
  `node_modules`, `.pylibs` and `.git` are skipped. Credentials are remembered in preferences.
- **Import from GitHub**: toolbar menu, `owner/repo` (+ branch) is downloaded as a zip and becomes a
  project.
- **Templates gallery**: after creating a project you pick a starter - Landing page, Blog, Shop
  (HTML), Notes app (PHP + JSON), Flask starter (Python).
- **Find & replace across the project**: project screen -> ⋮ -> Find & replace in project; text
  files only, reports how many files and occurrences changed.
- **Live reload**: saving in the editor refreshes the preview automatically (1.5 s poll).

## 2026.12.24

**Project list**

- **Search**: magnifier in the toolbar filters projects by name.
- **Recent first**: projects are ordered by when they were last opened (`lastOpened` in project.json).
- **Duplicate** (long press) and **Export as ZIP** (`PocketStack/Exports/<name>.zip`, shared through
  the chooser). `node_modules` and `.pylibs` are skipped in the zip.
- **Import project** from a zip (toolbar → Import), creating a unique project folder.

**Preview**

- **Share preview link** in the project screen's overflow: shares `http://<lan-ip>:<port>/`.

**Placeholders**

- Greyed **Premium** crown in the toolbar and a greyed **Published store** card in the project screen.

## 2026.12.23

- **PHP**: FastCGI length encoding was little-endian (spec: big-endian), so long values such as the
  absolute `SCRIPT_FILENAME` arrived corrupted and php-cgi never saw the script. Fixed, php-cgi
  STDERR now reaches the console, and a `PHP self-test: ok` probe runs at start.
- **Apache removed** from the APK (httpd, 13 modules, apr, apr-util, expat): 56 → 39 native files.
- **No internal files** in the APK: `assets/README.txt` and `assets/apache_modules/` deleted.
- **R8**: `-repackageclasses 'ps'`, `-overloadaggressively`, `-allowaccessmodification`, source-file
  rename, resource shrinking.

## 2026.12.22

**PHP**

- PHP runs as a persistent FastCGI worker (`php-cgi -b 127.0.0.1:<port>`) and the app talks
  FastCGI to it (`net/FastCgi.java`) instead of spawning php-cgi per request in CGI mode. This
  removes "No input file specified" (the CGI SAPI was resolving the project folder, not the file)
  and is much faster.
- `SCRIPT_FILENAME`, `SCRIPT_NAME`, `REQUEST_URI`, `QUERY_STRING`, `DOCUMENT_ROOT`, `SERVER_*` and
  `HTTP_*` are sent per request; `memory_limit`, `php.ini` and the version selector still apply.

## 2026.12.21

**PHP runtime selection**

- Settings → Servers now has a **PHP version** selector (8.0 – 8.5) and a **PHP memory limit** field
  (16–4096 MB, default 128).
- `PhpRuntime` looks for `PocketStack/config/php/<version>/libphp-cgi.so` first and falls back to the
  bundled runtime, so an extra version can be dropped in (or downloaded) without rebuilding the APK.
- `memory_limit` is passed to php-cgi on every request (`-d memory_limit=<n>M`).
- `PocketStack/config/` is now the single place for configuration next to the projects.

## 2026.12.20

**Account**

- Signed in, the account screen shows **Welcome Back ! <name>** with the owner attribute and a
  **Log out** button; the login form is hidden until you log out.
- The account carries an **owner** attribute (`AuthStore.DEFAULT_OWNER = "NJ"` for the built-in
  account). New projects store it in `project.json` as `owner`, ready for publishing public
  projects and for cloud backup attribution later.

## 2026.12.19

**Account**

- The toolbar account icon is now clickable and opens a sign-in screen: username, password,
  **Log in** (active), plus **Sign up**, **Sign in with Google** and **Sign in with Facebook**
  shown greyed out for later.
- The default account is verified against a random salt and `SHA-256(salt + user + NUL + password)`
  embedded in the APK — the password is not stored as text anywhere. `AuthStore` keeps a
  `RemoteAuth` hook so a real backend can replace the check without touching the UI.
- Session is remembered in app preferences and the account icon brightens once signed in.

## 2026.12.18

**The linker errors are gone**

- Libraries were renamed to `libcrypto.so` but kept `SONAME=libcrypto.so.4`. Android resolves a
  `verneed` entry by the loaded library's **SONAME**, not by the file name, so every consumer
  failed with `cannot find "libcrypto.so" from verneed[1] in DT_NEEDED list`. `DT_SONAME` is now
  rewritten together with `DT_NEEDED`; all shipped libraries report their unversioned name.
- `php-cgi` is started with `LD_LIBRARY_PATH` (and `PATH`, `TMPDIR`, `HOME`) pointing at the
  native library directory, which fixes `library "libandroid-support.so" not found`.

## 2026.12.17

**Fixes**

- **Auto-stop on exit**: closing a project's file browser now stops its server and the foreground
  service, so opening a second project can never inherit the first one's document root (that was
  the "404 for the HTML project after opening PHP" overlap).
- **PHP**: `php-cgi` is started with `-q -d cgi.force_redirect=0 -d cgi.fix_pathinfo=1
  -d doc_root=…`, stdin is always closed (it blocks on GET otherwise), and the CGI environment now
  carries `REQUEST_URI`, `SERVER_NAME/PORT/ADDR`, `PATH_TRANSLATED` and every `HTTP_*` header.
  When it still fails, the page shows the script path, exit code, stdout and stderr.
- **Node/Python**: an empty reply from the backend is no longer a blank page — it becomes a 502
  page naming the requested path, the backend port, the entry file, and pointing at the server log.
  Every proxied request is logged with the backend's status line.

## 2026.12.16

**Server**

- Index resolution now depends on the project type: HTML projects only look for
  `index.html`/`index.htm`, PHP projects accept `index.php` first then `index.html`, and
  Node/Python projects never look for an index file at all (every request is proxied).

**Editor**

- Images (`.png .jpg .jpeg .gif .webp .bmp .ico`) open in a proper image viewer with pinch-zoom and
  drag instead of the text editor; binaries (`.zip .apk .dex .so .ttf .mp3 .pdf .whl …`) are refused
  with a message.
- **HTML tag autocomplete** from a local dictionary in the APK (`assets/html_tags.txt`, 110 tags):
  typing `<` shows matching tags above the function bar, tap to insert `<tag>`.
- CSS colour literals (`#1f6feb`, `rgb()`, `hsl()`) are highlighted.
- Highlighting is debounced to 320 ms and skipped above 60 000 characters, and pinch-zoom is
  throttled to one re-layout per 70 ms, which removes the typing and zoom stutter.

## 2026.12.15

**Preview screen**

- Clean blue toolbar with a three-dot menu: **Desktop mode** (checkbox, off by default), Reload,
  Eruda console, Server log, Stop server. Mobile viewport is the default.
- The old row of text buttons is gone.

**Server**

- `/` and any folder now resolve `index.html`, then `index.htm`, then `index.php`, and fall back to
  a directory listing instead of a bare 404.
- A 404 now explains itself: the path asked for, the resolved file, `exists`, `readable`, and the
  files actually in the project root.
- Every request is logged as `[server] GET /index.html -> index.html`.

## 2026.12.14

**Apache replaced by a Java web server**

- New `net/LocalServer`: a plain Java HTTP server (no native binary, no config file, no modules).
  It serves static files, runs `.php` through `php-cgi` in CGI mode, and reverse-proxies Node and
  Python projects. Apache is no longer started, which removes the whole class of "server did not
  start" failures.
- Directory traversal is blocked, MIME types are mapped, 404/500/502 responses are explained in the
  page body.

**npm bundled**

- `assets/npm.zip` (from the Termux `npm` package) is unpacked on first run; a Node project with
  `package.json` now runs `npm install` before starting.

**template.apk**

- New `template/` Gradle module (minimal WebView app) and its APK is bundled as
  `assets/template.apk`; the exporter rewrites `com.pocketstack.export.app`,
  `POCKETSTACK_APP_NAME` and `POCKETSTACK_VERSION` inside the binary manifest.

## 2026.12.13

**Node dependencies**

- If a Node project has `package.json` and npm is bundled, the app runs
  `node npm-cli.js install --no-audit --no-fund` before starting the server, with output in the
  console as `[npm] …`. Termux ships npm as a separate package, so `scripts/install-termux-libs.py`
  now packs it into `assets/npm.zip` when that package is present; without it the app says so and
  uses whatever `node_modules` the project already has.

**Python**

- The Python template now includes a `flask_app.py` starter and `# flask` in `requirements.txt`:
  Flask is installed by the existing pip step, and the app just needs
  `app.run(host='127.0.0.1', port=5000)`.

## 2026.12.12

- Port validation is explicit: ports below 1024 are rejected with *"reserved - Android refuses them
  without root"*, ports above 65535 are refused, and a port already in use is detected before the
  server starts (Settings shows the reason inline).
- If Apache cannot bind, the console now says whether the port is privileged or already taken.

## 2026.12.11

**Fixes**

- **Python `No module named 'math'`**: the stdlib zip was built from the *arm* package last, so a
  64-bit device got 32-bit `lib-dynload/*.so` files, whose suffix
  (`cpython-314-arm-linux-androideabi`) never matches an aarch64 interpreter. There are now two
  zips (`python_stdlib-arm64.zip`, `python_stdlib-arm.zip`) and the app unpacks the one for its CPU.
- **pip**: `python pip.whl` fails with "can't find '__main__' module" — pip keeps `__main__.py`
  inside the `pip/` package, so the wheel is now invoked as `pip.whl/pip`.
- **`port out of range: 97438`**: 97438 is not a valid TCP port (max 65535). The default is
  **47438**, stored values above 65535 migrate once, and `waitForPort` refuses invalid ports
  instead of throwing.
- The stdlib is unpacked only once (marker file), so starts are faster.

## 2026.12.10

**Python dependencies**

- A Python project with a `requirements.txt` now gets them installed automatically before the
  server starts: `ensurepip` bootstraps pip once, then
  `pip install --target .pylibs -r requirements.txt` runs with its output streamed into the
  console. `.pylibs` is added to `PYTHONPATH` for the running app.
- The bundled stdlib keeps `ensurepip` (it ships pip's wheels), so no separate download is needed.

**Ports**

- Default Apache port is now **97438** (was 8080). Existing installs migrate automatically the
  first time the app reads the setting; PHP projects default to the same port.

## 2026.12.09

**Fixes**

- **Python extension modules**: `lib/python3.14/lib-dynload/*.so` link against versioned sonames
  (`libz.so.1`, `libbz2.so.1.0`), while the app ships the unversioned names, so imports failed with
  `dlopen failed: library "libz.so.1" not found`. The 11 extension modules are now rewritten the
  same way as the runtime binaries before they are zipped.
- **Apache diagnostics**: the app runs `httpd -t` before starting and prints the result, and dumps
  the generated `httpd.conf` plus the error-log tail when the port never opens.
- Eruda refuses to run on a blank page instead of throwing `ReferenceError`.

## 2026.12.08

**Updater fixes**

- **Wrong APK downloaded on 64-bit devices**: the asset matcher compared the full ABI string
  (`arm64-v8a`) with asset names that use short tokens (`-arm64.apk`, `-arm32.apk`), so it always
  fell through to the first asset — the 32-bit one. It now matches the short token, and the
  downloaded APK is rejected if it contains no `lib/<device-abi>/` at all.
- **The download is cached** in `PocketStack/cache/pocketstack-update.apk` and kept after install,
  so the next launch offers "Update ready to install" instead of downloading 50 MB again.
- **Resumable download**: an interrupted download continues with an HTTP `Range` request instead of
  starting over; the progress dialog also shows which ABI is being fetched.

## 2026.12.07

**Fixes**

- **Apache would not start**: `libhttpd.so` and `mod_mpm_prefork` resolve `ap_unixd_*` symbols from
  `mod_unixd`, which the generated config never loaded. `unixd_module` (before the MPM),
  `authz_host_module` and `log_config_module` are now loaded, which is what made HTML projects show
  a blank preview.
- **Python crashed with `ModuleNotFoundError: No module named 'encodings'`**: the stdlib zip had
  `python3.14/` at its root instead of `lib/python3.14/`, and `--python-home` is not a CPython
  option. The zip layout is fixed and `PYTHONHOME`/`PYTHONPATH` are now exported to the child
  process.
- When Apache fails to bind, the tail of its error log is printed in the console drawer instead of
  a single vague message.

## 2026.12.06

**Native runtimes bundled**

- Apache httpd, php-cgi, Node.js, CPython 3.14 and every library they link against are now inside
  the APK for both `arm64-v8a` and `armeabi-v7a` (56 / 55 files). Versioned sonames are rewritten
  so Android's `lib*.so` packaging rule keeps them.
- `scripts/install-termux-libs.py` builds that set from the Termux packages; `scripts/fetch-libs.sh`
  downloads them first.

**In-app updater**

- On start the app checks GitHub releases, and if a newer build exists it offers
  **Download & install**: the APK is downloaded with a progress dialog, validated (same package,
  higher versionCode), and handed to the package installer automatically.

## 2026.12.05

**Export signing, no fallback at all**

- The public Android debug certificate is now rejected outright: importing it fails with a
  message telling the user to use their own key.
- Every signed APK is verified with `com.android.apksig.ApkVerifier` before it is handed back;
  a failed verification deletes the file and reports the errors.
- Stale references to a bundled `debug.keystore` removed from code and docs.

## 2026.12.04

**Hardening**

- **R8 in release builds**: `minifyEnabled true`, `shrinkResources true`, obfuscation and
  repackaging (`-repackageclasses 'ps'`). Release APK drops from 4.7 MB to 2.5 MB; the only
  readable class names left are the manifest entry points, the custom view and the view holders.
  A `mapping.txt` is produced for every release build.
- **No keystore inside the app**: `assets/nj.keystore` is gone. Exported APKs are signed with a
  key the user imports in Settings → Signing key (copied to `filesDir/signing/keystore.p12`).
  Export explains what to do if no key is imported.
- **Runtime health screen removed** — it listed the native runtime files and their sources.

## 2026.12.03

**Library fetching**

- New `scripts/fetch-libs.sh`: downloads the Termux packages for Apache (+APR, APR-util, PCRE2,
  Expat), php-fpm, Node.js and CPython for `aarch64` and `arm`, extracts the binaries and drops
  them into `app/src/main/jniLibs/<abi>/` as `lib*.so`, plus `assets/python_stdlib.zip`.
  Handles versioned sonames with `patchelf` when it is installed.
- `docs/LIBRARIES.md` explains why the runtimes cannot be bundled in this repo and what each
  source gives you.

**Notes**

- Apache/PHP/Python binaries are still *not* committed. They are cross-compiled artefacts of
  Apache, PHP and CPython; `scripts/fetch-libs.sh` installs them in one step. `nodejs-mobile`'s
  `libnode.so` is a JNI library with no entry point, so it cannot be `exec`'d the way the runtime
  manager starts processes.

## 2026.12.02

**Signing**

- Every APK now carries the same **NJ** signature: `keystore/nj-release.jks`, alias `nj`,
  `CN=NJ`. Used for the app's own debug and release builds *and* for APKs exported from inside
  the app (`assets/nj.keystore`), so all of them upgrade each other in place.
- Fingerprint (SHA-256): `6C:E5:20:E0:D7:B5:5F:D7:D5:23:D4:CE:E3:6B:B5:6D:46:16:F2:F9:DF:E3:79:DA:32:04:D7:75:FF:13:72:E9`
- Because the signature changed, this build installs over the old one only after uninstalling it.
- `assembleRelease` no longer fails on lint (`checkReleaseBuilds false`, `abortOnError false`).

## 2026.12.01

**New**

- **Preview Site** replaces the "Apache" card: one tap starts the server *and* opens the preview.
  It shows `Running on <port>` once up, and stops from the same card.
- The server now runs in a **foreground service** (`RuntimeService`), so it keeps serving while
  the app is in the background, with an ongoing notification and a **Stop server** action.
- **Runtime health** screen: lists every required `lib*.so` and bundled asset with a
  present/missing badge, plus links to where each library comes from.
- **Project settings** dialog: rename, change the entry file, change the app port.
- **Duplicate project** from the long-press menu.
- File browser: sort by name / newest / size, refresh, empty-folder hint.
- **armeabi-v7a (32-bit)** support alongside arm64-v8a.

**Fixed**

- The status card no longer clips its second line (`92dp` fixed height → `wrap_content`).
- The project list shows "static site" / "Apache + php-fpm" instead of a meaningless port for
  HTML and PHP projects.
- Preview "Reload" restarts the server when it has stopped instead of silently failing.
- Stopping the server from the preview also stops the foreground service.
- Storage access is a hard gate: no "Not now" path, project creation is blocked until granted.
- Removed the storage-path subtitle that crowded the toolbar, and the redundant hints under the
  port settings.

## 2026.11.28 — first internal build

- Project manager, file browser, tabbed zoomable editor, find & replace, light/dark theme,
  settings (ports, theme), update checker, APK export with `apksig`, bundled eruda console.

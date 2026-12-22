# template/ - the APK that gets re-signed

`ApkExporter` never compiles anything. It copies `app/src/main/assets/template.apk`, injects the
user's project as `assets/www/`, renames the package in the binary manifest and signs the result.

This folder is a placeholder for that minimal WebView project. Two options:

1. **Static only** (smallest APK): one `Activity` with a full-screen `WebView` and
   `androidx.webkit`'s `WebViewAssetLoader` serving `assets/www/`. Nothing else. Exported apps
   show static sites and client-side JS only.
2. **Full runtime** (Apache/PHP/Node/Python inside the exported app): copy `RuntimeManager`,
   `HttpdConfigWriter`, `AssetInstaller`, `ProjectStore`, the `jniLibs` binaries and
   `assets/apache_modules` from `app/` into this module, and call
   `RuntimeManager.start(...)` before loading the WebView.

Its `AndroidManifest.xml` must contain these three literal strings, which
`AxmlStringPatcher` replaces:

```xml
<manifest package="POCKETSTACK_PKG" ...>
  <application android:label="POCKETSTACK_APP_NAME" ...>
    <activity ... android:versionName="POCKETSTACK_VERSION" />
```

Then:

```bash
./gradlew assembleRelease
cp app/build/outputs/apk/release/app-release-unsigned.apk \
   ../app/src/main/assets/template.apk
```

Full instructions, including the module list and the signing key: `../docs/SETUP_BINARIES.md`.

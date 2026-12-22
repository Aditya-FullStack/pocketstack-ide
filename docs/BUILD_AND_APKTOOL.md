# Compiling this project (and what apktool can and cannot do)

## 1. The honest answer about apktool

**apktool cannot compile this project.** apktool is a *disassembler/rebuilder for an already
built APK*: it decodes `classes.dex` into smali and resources into XML, and rebuilds an APK from
those. It has no Java compiler, no Android SDK, no Gradle, and no resource compiler
(`aapt2`) — it only re-packages what it was given.

A Gradle project written in Java has to be compiled by the Android toolchain:

```
Java sources ──javac──► classes ──d8──► classes.dex ──aapt2──► resources ──zip──► APK ──apksigner──► signed APK
                              ^ this whole chain is what Gradle + AGP drives for you
```

So use **Gradle** to build. Use **apktool** only for the two jobs it is good at:

1. **Patching an APK you already built** (change a string, swap an icon, edit a layout).
2. **Inspecting** the built APK — which is also the fastest way to check that
   `extractNativeLibs` and the `jniLibs` binaries really landed in it.

## 2. Build with Gradle (the real path)

Requirements: JDK 17, Android SDK with `platforms;android-34` and `build-tools;34.0.0`.

```bash
# 1. point Gradle at your SDK
echo "sdk.dir=/home/you/Android/Sdk" > local.properties
#    (or set ANDROID_HOME, or just open the folder in Android Studio - it writes this file)

# 2. build the debug APK
./gradlew assembleDebug
#    output: app/build/outputs/apk/debug/app-debug.apk

# 3. install on a connected phone
./gradlew installDebug
#    or: adb install -r app/build/outputs/apk/debug/app-debug.apk

# 4. release build (unsigned; sign it yourself)
./gradlew assembleRelease
```

No `local.properties`? Android Studio creates one when you open the project
(`File > Open` → pick this folder → let Gradle sync).

If the build fails on the first run with "SDK location not found", that is the missing
`local.properties` / `ANDROID_HOME` — nothing else.

### Common flags on a low-memory machine

```bash
./gradlew assembleDebug -Dorg.gradle.jvmargs="-Xmx1024m" --no-daemon --max-workers=1
```

## 3. Verify the build actually carries the runtimes

```bash
# list the packaged native libraries (must show lib/*/arm64-v8a/libhttpd.so etc.)
unzip -l app/build/outputs/apk/debug/app-debug.apk | grep "\.so"

# confirm the manifest flag survived packaging
aapt2 dump xmltree --file AndroidManifest.xml app/build/outputs/apk/debug/app-debug.apk \
  | grep -i extractNativeLibs
```

## 4. apktool workflow (patching, not compiling)

Install apktool (`brew install apktool`, `apt install apktool`, or the jar from
https://apktool.org). Then:

```bash
# --- decode the APK you built with Gradle
apktool d app-debug.apk -o decoded

# edit whatever you need inside decoded/, e.g.
#   decoded/res/values/strings.xml      (app name)
#   decoded/res/layout/activity_main.xml
#   decoded/assets/www/...              (project files, if you exported this way)
#   decoded/smali/...                   (bytecode - only if you know smali)

# --- rebuild it
apktool b decoded -o patched-unsigned.apk

# --- apktool output is unsigned; sign it before installing
keytool -genkeypair -keystore my.keystore -storetype PKCS12 -alias me \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -storepass secret -dname "CN=Me"
apksigner sign --ks my.keystore --ks-pass pass:secret \
        --out patched.apk patched-unsigned.apk
apksigner verify --print-certs patched.apk
adb install -r patched.apk
```

`apksigner` ships in `build-tools/34.0.0/`. If you use `apktool b` on an APK that contains
`lib/*/arm64-v8a/*.so`, keep the binaries untouched: apktool copies them through, but it does
**not** re-align them, and on Android 15 devices they must be 16 KB-page aligned
(`-Wl,-z,max-page-size=16384` at build time).

### Where apktool is genuinely useful in this project

- **Building `template.apk` by hand.** Instead of writing a second Android project, build a
  minimal WebView APK once, decode it with `apktool d`, edit `AndroidManifest.xml` so
  `package="POCKETSTACK_PKG"`, `android:label="POCKETSTACK_APP_NAME"` and
  `android:versionName="POCKETSTACK_VERSION"`, drop your project files into
  `decoded/assets/www/`, rebuild with `apktool b`, and copy the result to
  `app/src/main/assets/template.apk`. `AxmlStringPatcher` then rewrites those three
  placeholders at export time.
- **Debugging an exported APK** — decode it and read the manifest that was actually produced.

## 5. What you cannot do with apktool

| Task | apktool | Gradle |
|---|---|---|
| Compile the Java sources in `app/src/main/java` | ✗ | ✓ |
| Change a string/icon/layout of a built APK | ✓ | rebuild instead |
| Add a new Java class | ✗ (smali only) | ✓ |
| Resolve `androidx`/`apksig` dependencies | ✗ | ✓ |
| Sign the APK | ✗ (needs `apksigner`) | ✓ (debug) |
| Build `template.apk` from scratch | ✗ | ✓ |

Bundled assets
==============

nj.keystore         The "NJ" signing key used by ApkExporter (PKCS12, storepass/keypass
                    "nj-signing", alias "nj"). Identical to keystore/nj-release.jks, which the
                    Gradle build uses too, so every APK carries one signature.

template.apk        NOT BUNDLED. The on-device exporter copies this APK, injects the user's
                    project into assets/www/ and re-signs it. Build it from ../template/ -
                    see docs/SETUP_BINARIES.md.

python_stdlib.zip   NOT BUNDLED. Zipped Python standard library, unpacked to filesDir/python
                    on first run. See docs/SETUP_BINARIES.md.

apache_modules/     Optional fallback copies of Apache .so modules. Modules that live in
                    jniLibs/arm64-v8a as libmod_*.so are preferred, because Android 10+
                    refuses to dlopen libraries outside the app's native library directory.

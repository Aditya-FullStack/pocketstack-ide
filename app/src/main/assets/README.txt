Bundled assets
==============

(no keystore)       Signing keys are never shipped inside the app. The user imports a
                    .jks/.keystore from Settings -> Signing key; it is copied to
                    filesDir/signing/keystore.p12 and used by ApkExporter.

template.apk        NOT BUNDLED. The on-device exporter copies this APK, injects the user's
                    project into assets/www/ and re-signs it. Build it from ../template/ -
                    see docs/SETUP_BINARIES.md.

python_stdlib.zip   NOT BUNDLED. Zipped Python standard library, unpacked to filesDir/python
                    on first run. See docs/SETUP_BINARIES.md.

apache_modules/     Optional fallback copies of Apache .so modules. Modules that live in
                    jniLibs/arm64-v8a as libmod_*.so are preferred, because Android 10+
                    refuses to dlopen libraries outside the app's native library directory.

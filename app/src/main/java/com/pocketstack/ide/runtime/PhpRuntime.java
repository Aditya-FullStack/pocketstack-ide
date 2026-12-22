package com.pocketstack.ide.runtime;

import android.content.Context;

import com.pocketstack.ide.project.ProjectStore;
import com.pocketstack.ide.settings.Settings;

import java.io.File;

/**
 * Resolves which php-cgi to run.
 *
 * <p>The APK ships one runtime. Other versions are looked up in
 * {@code PocketStack/config/php/<version>/libphp-cgi.so}; drop a build there (or let the version
 * selector download one) and it is used instead, without touching the APK.
 */
public final class PhpRuntime {

    private PhpRuntime() {
    }

    public static File versionDir(Context ctx, String version) {
        return new File(new File(ProjectStore.configRoot(ctx), "php"), version);
    }

    public static boolean isInstalled(Context ctx, String version) {
        return new File(versionDir(ctx, version), "libphp-cgi.so").isFile();
    }

    /** Selected version if present, else the bundled one. */
    public static File resolve(Context ctx) {
        String version = Settings.phpVersion(ctx);
        File candidate = new File(versionDir(ctx, version), "libphp-cgi.so");
        if (candidate.isFile()) {
            return candidate;
        }
        return new File(ctx.getApplicationInfo().nativeLibraryDir, "libphp-cgi.so");
    }

    public static String describe(Context ctx) {
        String version = Settings.phpVersion(ctx);
        return isInstalled(ctx, version) ? version + " (PocketStack/config)" : version + " (bundled)";
    }

    /** "8.5" -> ["8.5", "8.4", "8.3", "8.2", "8.1"] for the selector. */
    public static String[] knownVersions() {
        return new String[]{"8.5", "8.4", "8.3", "8.2", "8.1", "8.0"};
    }
}

package com.pocketstack.ide.storage;


import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;

import java.io.File;

/**
 * Public storage location for projects: {@code /sdcard/PocketStack}.
 *
 * <p>Android 11+ needs {@code MANAGE_EXTERNAL_STORAGE} for a plain folder in shared storage;
 * on Android 10 and below the classic READ/WRITE permissions are enough. If the user refuses,
 * the app falls back to app-specific external storage so it stays usable.
 */
public final class Storage {

    public static final String FOLDER = "PocketStack";

    private Storage() {
    }

    public static File publicRoot() {
        return new File(Environment.getExternalStorageDirectory(), FOLDER);
    }

    public static File fallbackRoot(Context ctx) {
        return new File(ctx.getExternalFilesDir(null), FOLDER);
    }

    public static boolean hasAccess(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** True when the legacy runtime permission still has to be requested (API 26-29). */
    public static boolean needsLegacyPermission(Context ctx) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.R && !hasAccess(ctx);
    }

    /** Creates {@code /sdcard/PocketStack} if allowed; returns the folder actually in use. */
    public static File ensureRoot(Context ctx) {
        File pub = publicRoot();
        if (hasAccess(ctx)) {
            if (!pub.exists()) {
                //noinspection ResultOfMethodCallIgnored
                pub.mkdirs();
            }
            if (pub.isDirectory()) {
                return pub;
            }
        }
        File fb = fallbackRoot(ctx);
        if (!fb.exists()) {
            //noinspection ResultOfMethodCallIgnored
            fb.mkdirs();
        }
        return fb;
    }

    public static Uri settingsUri(Context ctx) {
        return Uri.parse("package:" + ctx.getPackageName());
    }

    public static String settingsAction() {
        return Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION;
    }

    public static String describeLocation(Context ctx) {
        File root = ensureRoot(ctx);
        return root.getAbsolutePath();
    }
}

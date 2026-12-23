package com.nj.pocketweb.storage;


import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;

import java.io.File;

/**
 * Public storage location for projects: {@code /sdcard/PocketWeb}.
 *
 * <p>Android 11+ needs {@code MANAGE_EXTERNAL_STORAGE} for a plain folder in shared storage;
 * on Android 10 and below the classic READ/WRITE permissions are enough. If the user refuses,
 * the app falls back to app-specific external storage so it stays usable.
 */
public final class Storage {

    public static final String FOLDER = "PocketWeb";

    /** Folder used by builds before the rename; migrated once on first run. */
    private static final String LEGACY_FOLDER = "PocketStack";

    private Storage() {
    }

    public static File publicRoot() {
        return new File(Environment.getExternalStorageDirectory(), FOLDER);
    }

    public static File fallbackRoot(Context ctx) {
        return new File(ctx.getExternalFilesDir(null), FOLDER);
    }

    /**
     * Moves {@code /sdcard/PocketStack} to {@code /sdcard/PocketWeb} once, so projects, config and
     * logs survive the app rename. A rename is atomic on the same volume; if it fails the folders
     * are copied instead.
     */
    private static void migrateLegacyFolder(Context ctx) {
        if (ctx.getSharedPreferences("layout", Context.MODE_PRIVATE)
                .getBoolean("folder_renamed", false)) {
            return;
        }
        File legacy = new File(Environment.getExternalStorageDirectory(), LEGACY_FOLDER);
        File target = publicRoot();
        if (legacy.isDirectory() && !target.exists()) {
            if (!legacy.renameTo(target)) {
                copyTree(legacy, target);
            }
        }
        ctx.getSharedPreferences("layout", Context.MODE_PRIVATE).edit()
                .putBoolean("folder_renamed", true).apply();
    }

    private static void copyTree(File from, File to) {
        if (!to.exists() && !to.mkdirs()) {
            return;
        }
        File[] children = from.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            File target = new File(to, child.getName());
            if (child.isDirectory()) {
                copyTree(child, target);
            } else {
                try (java.io.InputStream in = new java.io.FileInputStream(child);
                     java.io.OutputStream out = new java.io.FileOutputStream(target)) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                    }
                } catch (Exception ignored) {
                    // Best effort: a single unreadable file must not block the app.
                }
            }
        }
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

    /** Creates {@code /sdcard/PocketWeb} if allowed; returns the folder actually in use. */
    public static File ensureRoot(Context ctx) {
        File pub = publicRoot();
        if (hasAccess(ctx)) {
            migrateLegacyFolder(ctx);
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

package com.pocketstack.ide.update;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.pocketstack.ide.storage.Storage;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Downloads a release APK into PocketStack/cache and hands it to the package installer. */
public final class Updater {

    public interface Listener {
        void onProgress(int percent);

        void onDownloaded(File apk);

        void onError(String message);
    }

    private Updater() {
    }

    public static File cacheDir(Context ctx) {
        File dir = new File(Storage.ensureRoot(ctx), "cache");
        if (!dir.exists() && !dir.mkdirs()) {
            dir = new File(ctx.getCacheDir(), "updates");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    public static File updateFile(Context ctx) {
        return new File(cacheDir(ctx), "pocketstack-update.apk");
    }

    private static File partialFile(Context ctx) {
        return new File(cacheDir(ctx), "pocketstack-update.apk.part");
    }

    /** A previously downloaded, still-valid update, or null. */
    public static File cachedUpdate(Context ctx) {
        File apk = updateFile(ctx);
        if (!apk.isFile() || apk.length() == 0) {
            return null;
        }
        return validate(ctx, apk) == null ? apk : null;
    }

    /** Resumes a half-finished download when one is lying around. */
    public static void download(Context ctx, String apkUrl, Listener listener) {
        File target = updateFile(ctx);
        File partial = partialFile(ctx);
        HttpURLConnection connection = null;
        try {
            long already = partial.isFile() ? partial.length() : 0;
            connection = (HttpURLConnection) new URL(apkUrl).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("User-Agent", "PocketStack/" + UpdateChecker.currentVersion());
            connection.setInstanceFollowRedirects(true);
            if (already > 0) {
                connection.setRequestProperty("Range", "bytes=" + already + "-");
            }
            int code = connection.getResponseCode();
            boolean resuming = code == HttpURLConnection.HTTP_PARTIAL;
            if (code != HttpURLConnection.HTTP_OK && !resuming) {
                listener.onError("Download failed (HTTP " + code + ")");
                return;
            }
            if (!resuming) {
                already = 0;
            }
            long total = connection.getContentLength() + already;
            try (InputStream in = connection.getInputStream();
                 FileOutputStream out = new FileOutputStream(partial, resuming)) {
                byte[] buffer = new byte[128 * 1024];
                long done = already;
                int read;
                int lastPercent = -1;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                    done += read;
                    if (total > 0) {
                        int percent = (int) (done * 100 / total);
                        if (percent != lastPercent) {
                            lastPercent = percent;
                            listener.onProgress(percent);
                        }
                    }
                }
            }
            if (target.exists() && !target.delete()) {
                listener.onError("Cannot replace the cached update");
                return;
            }
            if (!partial.renameTo(target)) {
                listener.onError("Cannot move the downloaded file");
                return;
            }
            String problem = validate(ctx, target);
            if (problem != null) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
                listener.onError(problem);
                return;
            }
            listener.onDownloaded(target);
        } catch (Exception e) {
            listener.onError(e.getMessage() == null ? e.toString() : e.getMessage());
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** Rejects anything that is not a newer build of this app for this CPU architecture. */
    private static String validate(Context ctx, File apk) {
        PackageManager pm = ctx.getPackageManager();
        PackageInfo info = pm.getPackageArchiveInfo(apk.getAbsolutePath(), 0);
        if (info == null) {
            return "The downloaded file is not a valid APK";
        }
        if (!ctx.getPackageName().equals(info.packageName)) {
            return "That APK is for a different app (" + info.packageName + ")";
        }
        int current = 0;
        try {
            current = pm.getPackageInfo(ctx.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException ignored) {
            // Cannot happen for our own package.
        }
        long incoming = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? info.getLongVersionCode() : info.versionCode;
        if (incoming <= current) {
            return "That build (" + incoming + ") is not newer than this one (" + current + ")";
        }
        if (!hasNativeLibForDevice(apk)) {
            return "That APK is built for a different CPU (" + Build.SUPPORTED_ABIS[0]
                    + " needed). Install the matching file from the release page.";
        }
        return null;
    }

    /** True when the APK actually contains lib/<one-of-our-abis>/. */
    private static boolean hasNativeLibForDevice(File apk) {
        try (ZipFile zip = new ZipFile(apk)) {
            for (String abi : Build.SUPPORTED_ABIS) {
                ZipEntry probe = zip.getEntry("lib/" + abi + "/");
                if (probe != null) {
                    return true;
                }
                java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    if (entries.nextElement().getName().startsWith("lib/" + abi + "/")) {
                        return true;
                    }
                }
            }
        } catch (IOException ignored) {
            return false;
        }
        return false;
    }

    public static void install(Context ctx, File apk) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !ctx.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(ctx, "Allow \"Install unknown apps\" for PocketStack, then retry",
                    Toast.LENGTH_LONG).show();
            try {
                ctx.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + ctx.getPackageName()))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ignored) {
                // The user can open Settings manually.
            }
            return;
        }
        Uri uri;
        try {
            uri = FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".fileprovider", apk);
        } catch (IllegalArgumentException e) {
            // The file lives outside the roots declared in file_paths.xml: copy it into the
            // app cache (which is declared) and try once more instead of crashing.
            File fallback = new File(ctx.getCacheDir(), "update-install.apk");
            try (InputStream in = new FileInputStream(apk);
                 FileOutputStream out = new FileOutputStream(fallback)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                }
            } catch (Exception copyError) {
                Toast.makeText(ctx, "Cannot prepare the update for install: " + copyError.getMessage(),
                        Toast.LENGTH_LONG).show();
                return;
            }
            uri = FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".fileprovider", fallback);
        }
        Intent intent = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(ctx, "No installer available: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}

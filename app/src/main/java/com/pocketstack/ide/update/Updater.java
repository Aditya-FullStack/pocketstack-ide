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

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Downloads a release APK and hands it to the package installer. */
public final class Updater {

    public interface Listener {
        void onProgress(int percent);

        void onDownloaded(File apk);

        void onError(String message);
    }

    private Updater() {
    }

    public static File updateFile(Context ctx) {
        return new File(ctx.getCacheDir(), "pocketstack-update.apk");
    }

    /** Runs on a worker thread; callbacks arrive on that same thread. */
    public static void download(Context ctx, String apkUrl, Listener listener) {
        File target = updateFile(ctx);
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(apkUrl).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("User-Agent", "PocketStack/" + UpdateChecker.currentVersion());
            connection.setInstanceFollowRedirects(true);
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                listener.onError("Download failed (HTTP " + code + ")");
                return;
            }
            int total = connection.getContentLength();
            try (InputStream in = connection.getInputStream();
                 FileOutputStream out = new FileOutputStream(target)) {
                byte[] buffer = new byte[64 * 1024];
                long done = 0;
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

    /** Rejects anything that is not a newer build of this same app. */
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
        return null;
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
        Uri uri = FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".fileprovider", apk);
        Intent intent = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(intent);
    }
}

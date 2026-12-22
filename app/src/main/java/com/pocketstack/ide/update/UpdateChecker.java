package com.pocketstack.ide.update;

import com.pocketstack.ide.BuildConfig;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Checks the project's GitHub releases for a newer version.
 *
 * <p>The repository below is a placeholder: until releases are actually published there the
 * call fails (404 / no network) and the app reports "could not check" instead of pretending.
 * Point {@link #OWNER}/{@link #REPO} at the real repository once it exists.
 */
public final class UpdateChecker {

    public static final String OWNER = "Aditya-FullStack";
    public static final String REPO = "pocketstack-ide";
    public static final String API_URL =
            "https://api.github.com/repos/" + OWNER + "/" + REPO + "/releases/latest";

    private UpdateChecker() {
    }

    public static final class Result {
        public final boolean checked;
        public final boolean hasUpdate;
        public final String currentVersion;
        public final String latestVersion;
        public final String downloadUrl;
        public final String apkUrl;
        public final String notes;
        public final String error;

        Result(boolean checked, boolean hasUpdate, String currentVersion, String latestVersion,
               String downloadUrl, String apkUrl, String notes, String error) {
            this.checked = checked;
            this.hasUpdate = hasUpdate;
            this.currentVersion = currentVersion;
            this.latestVersion = latestVersion;
            this.downloadUrl = downloadUrl;
            this.apkUrl = apkUrl;
            this.notes = notes;
            this.error = error;
        }
    }

    public interface Callback {
        void onResult(Result result);
    }

    public static String currentVersion() {
        return BuildConfig.VERSION_NAME;
    }

    public static void check(Context ctx, Callback callback) {
        final Handler main = new Handler(Looper.getMainLooper());
        final String current = currentVersion();
        new Thread(() -> {
            Result result;
            try {
                result = fetch(current);
            } catch (Exception e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                result = new Result(true, false, current, null, null, null, null,
                        "Could not reach GitHub (" + message + ")");
            }
            final Result out = result;
            main.post(() -> callback.onResult(out));
        }, "update-check").start();
    }

    private static Result fetch(String current) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(API_URL).openConnection();
        connection.setConnectTimeout(7000);
        connection.setReadTimeout(7000);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("User-Agent", "PocketStack/" + current);
        try {
            int code = connection.getResponseCode();
            if (code == 404) {
                return new Result(true, false, current, null, null, null, null,
                        "No releases published yet for " + OWNER + "/" + REPO);
            }
            if (code != 200) {
                return new Result(true, false, current, null, null, null, null,
                        "GitHub returned HTTP " + code);
            }
            String body = read(connection.getInputStream());
            JSONObject json = new JSONObject(body);
            String tag = json.optString("tag_name", "").replaceFirst("^v", "");
            String url = json.optString("html_url", "");
            String notes = json.optString("body", "");
            String apk = null;
            org.json.JSONArray assets = json.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.optJSONObject(i);
                    if (asset == null) {
                        continue;
                    }
                    String name = asset.optString("name", "").toLowerCase();
                    if (!name.endsWith(".apk")) {
                        continue;
                    }
                    String assetUrl = asset.optString("browser_download_url", null);
                    // Release assets are named ...-arm64.apk / ...-arm32.apk, so match the
                    // short token rather than the full ABI string ("arm64-v8a").
                    if (name.contains(abiToken())) {
                        apk = assetUrl;
                        break;
                    }
                    if (apk == null) {
                        apk = assetUrl;
                    }
                }
            }
            boolean newer = !tag.isEmpty() && isNewer(tag, current);
            return new Result(true, newer, current, tag, url, apk, notes, null);
        } finally {
            connection.disconnect();
        }
    }

    /** "arm64" or "arm32": the token used in the release asset names. */
    public static String abiToken() {
        String[] abis = android.os.Build.SUPPORTED_ABIS;
        String primary = abis.length > 0 ? abis[0] : "arm64-v8a";
        if (primary.startsWith("arm64")) {
            return "arm64";
        }
        if (primary.startsWith("armeabi") || primary.startsWith("arm")) {
            return "arm32";
        }
        return primary;
    }

    private static String read(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }

    /** Dotted numeric compare: "1.2.10" is newer than "1.2.9". */
    static boolean isNewer(String candidate, String current) {
        String[] a = candidate.split("[^0-9]");
        String[] b = current.split("[^0-9]");
        int length = Math.max(a.length, b.length);
        for (int i = 0; i < length; i++) {
            int x = i < a.length && !a[i].isEmpty() ? Integer.parseInt(a[i]) : 0;
            int y = i < b.length && !b[i].isEmpty() ? Integer.parseInt(b[i]) : 0;
            if (x != y) {
                return x > y;
            }
        }
        return false;
    }
}

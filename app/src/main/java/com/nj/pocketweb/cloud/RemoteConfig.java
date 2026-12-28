package com.nj.pocketweb.cloud;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import org.json.JSONObject;

/**
 * Lists that live on the server (allowed emails, admin emails, premium emails) so they can be
 * changed with one SQL statement - no app update needed.
 *
 * <p>Fetched with the public key and cached; the built-in defaults are used until the first fetch.
 */
public final class RemoteConfig {

    private static final String PREFS = "remote_config";
    private static final String KEY_ALLOWED = "allowed_emails";
    private static final String KEY_ADMINS = "admin_emails";
    private static final String KEY_PREMIUM = "premium_emails";
    private static final String KEY_DEBUG_PIN = "debug_pin";
    private static final String KEY_APK_HASHES = "apk_sha256";

    /** PIN for the debug menu when the server has not sent one yet. */
    public static final String DEFAULT_DEBUG_PIN = "8000";

    private static final String DEFAULT_ALLOWED = "njgroups.business@gmail.com";
    private static final String DEFAULT_ADMINS = "njgroups.business@gmail.com";

    private RemoteConfig() {
    }

    /** Blocking network call - run it on a worker thread. Never throws. */
    public static void refresh(Context ctx) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(
                    SupabaseConfig.URL + "/rest/v1/rpc/app_config").openConnection();
            c.setRequestMethod("POST");
            c.setRequestProperty("apikey", SupabaseConfig.ANON_KEY);
            c.setRequestProperty("Content-Type", "application/json");
            c.setDoOutput(true);
            c.setConnectTimeout(60000);
            c.setReadTimeout(60000);
            try (OutputStream out = c.getOutputStream()) {
                out.write("{}".getBytes(StandardCharsets.UTF_8));
            }
            if (c.getResponseCode() >= 400) {
                return;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line);
                }
            }
            JSONObject json = new JSONObject(sb.toString());
            SharedPreferences.Editor e = prefs(ctx).edit();
            e.putString(KEY_ALLOWED, json.optString("allowed_emails", DEFAULT_ALLOWED));
            e.putString(KEY_ADMINS, json.optString("admin_emails", DEFAULT_ADMINS));
            e.putString(KEY_PREMIUM, json.optString("premium_emails", ""));
            e.putString(KEY_DEBUG_PIN, json.optString("debug_pin", DEFAULT_DEBUG_PIN));
            e.putString(KEY_APK_HASHES, json.optString("apk_sha256", ""));
            e.apply();
        } catch (Exception ignored) {
            // Offline: keep the cached lists.
        }
    }

    public static boolean isAllowed(Context ctx, String email) {
        return inList(prefs(ctx).getString(KEY_ALLOWED, DEFAULT_ALLOWED), email);
    }

    public static boolean isAdminEmail(Context ctx, String email) {
        return inList(prefs(ctx).getString(KEY_ADMINS, DEFAULT_ADMINS), email);
    }

    /** The 4 digit PIN of the debug menu, kept on the server (app_config -> debug_pin). */
    public static String debugPin(Context ctx) {
        String pin = prefs(ctx).getString(KEY_DEBUG_PIN, DEFAULT_DEBUG_PIN);
        return pin == null || pin.trim().isEmpty() ? DEFAULT_DEBUG_PIN : pin.trim();
    }

    public static boolean isPremiumEmail(Context ctx, String email) {
        return inList(prefs(ctx).getString(KEY_PREMIUM, ""), email);
    }

    /**
     * SHA-256 hashes of the APKs the server accepts (comma separated, one per ABI).
     * Empty when the server has none set, which means the hash check is skipped.
     */
    public static String apkHashes(Context ctx) {
        String value = prefs(ctx).getString(KEY_APK_HASHES, "");
        return value == null ? "" : value.trim();
    }

    private static boolean inList(String csv, String email) {
        if (email == null || csv == null || csv.trim().isEmpty()) {
            return false;
        }
        String clean = email.trim().toLowerCase(Locale.US);
        for (String part : csv.split(",")) {
            if (part.trim().toLowerCase(Locale.US).equals(clean)) {
                return true;
            }
        }
        return false;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

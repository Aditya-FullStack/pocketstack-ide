package com.nj.pocketweb.cloud;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import androidx.browser.customtabs.CustomTabsIntent;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Google sign-in through Supabase Auth, opened in a Custom Tab (no Google SDK needed). */
public final class SupabaseAuth {

    public static String authorizeUrl() {
        return SupabaseConfig.URL + "/auth/v1/authorize?provider=google&redirect_to="
                + Uri.encode(SupabaseConfig.REDIRECT);
    }

    public static void start(Activity activity) throws IOException {
        if (!SupabaseConfig.isConfigured()) {
            throw new IOException("Supabase is not configured yet");
        }
        CustomTabsIntent tab = new CustomTabsIntent.Builder().build();
        tab.launchUrl(activity, Uri.parse(authorizeUrl()));
    }

    /**
     * Handles the redirect: Supabase returns the tokens in the fragment
     * (#access_token=...&refresh_token=...&expires_in=...).
     *
     * @return the signed-in email, or null when the redirect carried no tokens.
     */
    public static String handleRedirect(android.content.Context ctx, Intent intent) throws IOException {
        Uri data = intent == null ? null : intent.getData();
        if (data == null) {
            return null;
        }
        String fragment = data.getFragment();
        String query = data.getEncodedQuery();
        String source = fragment != null && fragment.contains("access_token") ? fragment : query;
        if (source == null || !source.contains("access_token")) {
            return null;
        }
        String access = value(source, "access_token");
        String refresh = value(source, "refresh_token");
        String user = fetchEmail(access);
        Session.save(ctx, access, refresh, user == null ? "" : userId(access), user);
        return user;
    }

    private static String value(String source, String key) {
        for (String part : source.split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).equals(key)) {
                return Uri.decode(part.substring(eq + 1));
            }
        }
        return null;
    }

    private static String userId(String access) {
        JSONObject me = user(access);
        return me == null ? "" : me.optString("id", "");
    }

    private static String fetchEmail(String access) {
        JSONObject me = user(access);
        return me == null ? null : me.optString("email", null);
    }

    private static JSONObject user(String access) {
        if (access == null) {
            return null;
        }
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(SupabaseConfig.URL + "/auth/v1/user")
                    .openConnection();
            c.setRequestProperty("apikey", SupabaseConfig.ANON_KEY);
            c.setRequestProperty("Authorization", "Bearer " + access);
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            if (c.getResponseCode() >= 400) {
                return null;
            }
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line);
                }
                return new JSONObject(sb.toString());
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Exchanges the refresh token for a new access token; returns it, or null if it failed. */
    public static String refresh(android.content.Context ctx) {
        String refresh = Session.refreshToken(ctx);
        if (refresh == null) {
            return null;
        }
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(
                    SupabaseConfig.URL + "/auth/v1/token?grant_type=refresh_token").openConnection();
            c.setRequestMethod("POST");
            c.setRequestProperty("apikey", SupabaseConfig.ANON_KEY);
            c.setRequestProperty("Content-Type", "application/json");
            c.setDoOutput(true);
            try (OutputStream out = c.getOutputStream()) {
                out.write(new JSONObject().put("refresh_token", refresh).toString()
                        .getBytes(StandardCharsets.UTF_8));
            }
            if (c.getResponseCode() >= 400) {
                return null;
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
            String access = json.optString("access_token", null);
            String newRefresh = json.optString("refresh_token", refresh);
            if (access != null) {
                Session.save(ctx, access, newRefresh, Session.userId(ctx), Session.email(ctx));
            }
            return access;
        } catch (Exception e) {
            return null;
        }
    }

    /** Returns a usable access token, refreshing it when it is close to expiring. */
    public static String validToken(android.content.Context ctx) {
        String token = Session.accessToken(ctx);
        if (token == null) {
            return null;
        }
        if (System.currentTimeMillis() > Session.expiresAt(ctx) - 120_000L) {
            String fresh = refresh(ctx);
            return fresh != null ? fresh : token;
        }
        return token;
    }

    /**
     * Username/password login against the app_users table (through the app_login RPC, which checks
     * a bcrypt hash server-side). Returns the owner name on success, null otherwise.
     */
    public static String loginWithPassword(android.content.Context ctx, String username,
                                           String password) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(SupabaseConfig.URL + "/rest/v1/rpc/app_login")
                .openConnection();
        c.setRequestMethod("POST");
        c.setRequestProperty("apikey", SupabaseConfig.ANON_KEY);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("Accept", "application/json");
        c.setDoOutput(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        try (OutputStream out = c.getOutputStream()) {
            JSONObject body = new JSONObject();
            body.put("p_username", username);
            body.put("p_password", password);
            out.write(body.toString().getBytes(StandardCharsets.UTF_8));
        } catch (org.json.JSONException e) {
            throw new IOException("Could not build the login request", e);
        }
        if (c.getResponseCode() >= 400) {
            throw new IOException("Login failed: HTTP " + c.getResponseCode());
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line);
            }
        }
        String raw = sb.toString().trim();
        if (raw.isEmpty() || "null".equals(raw) || "\"\"".equals(raw)) {
            return null;
        }
        return raw.replaceAll("^\"|\"$", "");
    }

    public static void signOut(android.content.Context ctx) {
        Session.clear(ctx);
    }

    private SupabaseAuth() {
    }
}

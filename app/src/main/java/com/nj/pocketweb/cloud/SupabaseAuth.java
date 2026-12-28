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

    /** PKCE: the verifier stays in the app, only its SHA-256 goes to Supabase. */
    private static String newVerifier() {
        byte[] bytes = new byte[32];
        new java.security.SecureRandom().nextBytes(bytes);
        return android.util.Base64.encodeToString(bytes,
                android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP
                        | android.util.Base64.NO_PADDING);
    }

    private static String challengeFor(String verifier) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.UTF_8));
            return android.util.Base64.encodeToString(digest,
                    android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP
                            | android.util.Base64.NO_PADDING);
        } catch (Exception e) {
            return null;
        }
    }

    public static String authorizeUrl() {
        return SupabaseConfig.URL + "/auth/v1/authorize?provider=google&redirect_to="
                + Uri.encode(SupabaseConfig.REDIRECT);
    }

    public static void start(Activity activity) throws IOException {
        if (!SupabaseConfig.isConfigured()) {
            throw new IOException("Supabase is not configured yet");
        }
        String verifier = newVerifier();
        Session.saveVerifier(activity, verifier);
        String challenge = challengeFor(verifier);
        Uri url = Uri.parse(authorizeUrl())
                .buildUpon()
                .appendQueryParameter("flow_type", "pkce")
                .appendQueryParameter("code_challenge", challenge)
                .appendQueryParameter("code_challenge_method", "s256")
                .build();
        try {
            new CustomTabsIntent.Builder().build().launchUrl(activity, url);
        } catch (Exception e) {
            // No browser with Custom Tabs support: open it in the normal browser instead.
            activity.startActivity(new Intent(Intent.ACTION_VIEW, url));
        }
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

        // Errors come back as ?error=...&error_description=...
        if (query != null && query.contains("error=")) {
            throw new IOException(value(query, "error_description") != null
                    ? value(query, "error_description") : value(query, "error"));
        }
        if (source == null) {
            return null;
        }
        // PKCE: Supabase sends ?code=..., which is exchanged for tokens with the stored verifier.
        if (source.contains("code=") && !source.contains("access_token")) {
            String code = value(source, "code");
            if (code != null) {
                return exchangeCode(ctx, code);
            }
        }
        if (!source.contains("access_token")) {
            return null;
        }
        String access = value(source, "access_token");
        String refresh = value(source, "refresh_token");
        String user = fetchEmail(access);
        Session.save(ctx, access, refresh, user == null ? "" : userId(access), user);
        return user;
    }

    /** Exchanges the PKCE code for a session. */
    private static String exchangeCode(android.content.Context ctx, String code) throws IOException {
        String verifier = Session.verifier(ctx);
        if (verifier == null) {
            throw new IOException("Sign-in expired, please try again");
        }
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(
                    SupabaseConfig.URL + "/auth/v1/token?grant_type=pkce").openConnection();
            c.setRequestMethod("POST");
            c.setRequestProperty("apikey", SupabaseConfig.ANON_KEY);
            c.setRequestProperty("Content-Type", "application/json");
            c.setDoOutput(true);
            JSONObject body = new JSONObject();
            body.put("auth_code", code);
            body.put("code_verifier", verifier);
            try (OutputStream out = c.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (c.getResponseCode() >= 400) {
                throw new IOException("Sign-in failed (HTTP " + c.getResponseCode() + ")");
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
            String refresh = json.optString("refresh_token", null);
            if (access == null) {
                throw new IOException("No token in the sign-in response");
            }
            String email = fetchEmail(access);
            Session.save(ctx, access, refresh, userId(access), email);
            return email;
        } catch (org.json.JSONException e) {
            throw new IOException("Could not read the sign-in response", e);
        }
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
            c.setConnectTimeout(60000);
            c.setReadTimeout(60000);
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
        c.setConnectTimeout(60000);
        c.setReadTimeout(60000);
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

    /** The main app owner is the Google account on this allow-list. */
    public static final String ADMIN_EMAIL = "njgroups.business@gmail.com";

    /** True when the signed-in account (Google email or username) is on the owner list. */
    public static boolean isAdmin(android.content.Context ctx) {
        String user = com.nj.pocketweb.auth.AuthStore.currentUser(ctx);
        if (user == null) {
            return false;
        }
        return RemoteConfig.isAdminEmail(ctx, user)
                || ADMIN_EMAIL.equalsIgnoreCase(user.trim());
    }

    /** True when this username/password account is the main app owner (checked on the server). */
    public static boolean ownerAccount(android.content.Context ctx, String username,
                                       String password) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(SupabaseConfig.URL
                    + "/rest/v1/rpc/app_owner_check").openConnection();
            c.setRequestMethod("POST");
            c.setRequestProperty("apikey", SupabaseConfig.ANON_KEY);
            c.setRequestProperty("Content-Type", "application/json");
            c.setDoOutput(true);
            JSONObject body = new JSONObject();
            body.put("p_username", username);
            body.put("p_password", password);
            try (OutputStream out = c.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (c.getResponseCode() >= 400) {
                return false;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line);
                }
            }
            return "true".equals(sb.toString().trim());
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Runs an admin RPC. The Google owner uses the session token; the owner username account
     * passes its username and password instead (the server checks the owner flag).
     */
    private static String adminRpc(android.content.Context ctx, String fn, JSONObject body)
            throws IOException {
        String token = validToken(ctx);
        if (token != null) {
            return rpc(ctx, token, fn, body);
        }
        String secret = com.nj.pocketweb.auth.AuthStore.secret(ctx);
        if (secret == null || !isAdmin(ctx)) {
            throw new IOException("Sign in with Google first");
        }
        try {
            body.put("p_actor", com.nj.pocketweb.auth.AuthStore.currentUser(ctx));
            body.put("p_secret", secret);
        } catch (org.json.JSONException e) {
            throw new IOException("Could not build the request", e);
        }
        return rpc(ctx, SupabaseConfig.ANON_KEY, fn, body);
    }

    /** Every app_users row, newest last. Only the main owner may call this (checked server-side). */
    public static java.util.List<String[]> adminListUsers(android.content.Context ctx)
            throws IOException {
        String raw = adminRpc(ctx, "app_admin_list_users", new JSONObject());
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        try {
            org.json.JSONArray array = new org.json.JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                org.json.JSONObject o = array.getJSONObject(i);
                rows.add(new String[]{
                        o.optString("username", ""),
                        o.optString("password", ""),
                        o.optString("owner", ""),
                        String.valueOf(o.optBoolean("is_active", true)),
                        String.valueOf(o.optBoolean("premium", false))});
            }
        } catch (org.json.JSONException e) {
            throw new IOException("Unexpected list response", e);
        }
        return rows;
    }

    /** Turns premium on or off for an account (main owner only). */
    public static void adminSetPremium(android.content.Context ctx, String username,
                                       boolean premium) throws IOException {
        try {
            JSONObject body = new JSONObject();
            body.put("p_username", username);
            body.put("p_premium", premium);
            adminRpc(ctx, "app_admin_set_premium", body);
        } catch (org.json.JSONException e) {
            throw new IOException("Could not build the request", e);
        }
    }

    /** Every cloud backup of every user (main owner only). */
    public static java.util.List<String[]> adminListBackups(android.content.Context ctx)
            throws IOException {
        String raw = adminRpc(ctx, "app_admin_list_backups", new JSONObject());
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        try {
            org.json.JSONArray array = new org.json.JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                org.json.JSONObject o = array.getJSONObject(i);
                rows.add(new String[]{
                        o.optString("id", ""),
                        o.optString("email", ""),
                        o.optString("project_name", ""),
                        String.valueOf(o.optLong("size_bytes", 0))});
            }
        } catch (org.json.JSONException e) {
            throw new IOException("Unexpected backup list", e);
        }
        return rows;
    }

    public static void adminDeleteBackup(android.content.Context ctx, String id) throws IOException {
        try {
            JSONObject body = new JSONObject();
            body.put("p_id", id);
            adminRpc(ctx, "app_admin_delete_backup", body);
        } catch (org.json.JSONException e) {
            throw new IOException("Could not build the request", e);
        }
    }

    public static void adminSetUser(android.content.Context ctx, String username, String password,
                                    boolean active) throws IOException {
        try {
            JSONObject body = new JSONObject();
            body.put("p_username", username);
            body.put("p_password", password);
            body.put("p_owner", username.toLowerCase(java.util.Locale.US));
            body.put("p_active", active);
            adminRpc(ctx, "app_admin_set_user", body);
        } catch (org.json.JSONException e) {
            throw new IOException("Could not build the request", e);
        }
    }

    public static void adminDeleteUser(android.content.Context ctx, String username)
            throws IOException {
        try {
            JSONObject body = new JSONObject();
            body.put("p_username", username);
            adminRpc(ctx, "app_admin_delete_user", body);
        } catch (org.json.JSONException e) {
            throw new IOException("Could not build the request", e);
        }
    }

    /** Records one debug-menu open on the server (who, which device). */
    public static void debugLogAdd(android.content.Context ctx, String actor, String deviceId) {
        try {
            JSONObject body = new JSONObject();
            body.put("p_actor", actor == null ? "" : actor);
            body.put("p_device", deviceId == null ? "" : deviceId);
            rpc(ctx, SupabaseConfig.ANON_KEY, "app_debug_log_add", body);
        } catch (Exception ignored) {
            // The log is a record, not a gate.
        }
    }

    /** True when this device id is banned on the server. */
    public static boolean deviceBanned(android.content.Context ctx, String deviceId) {
        try {
            JSONObject body = new JSONObject();
            body.put("p_device", deviceId == null ? "" : deviceId);
            String raw = rpc(ctx, SupabaseConfig.ANON_KEY, "app_ban_check", body);
            return "true".equals(raw.trim());
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Sends this APK's hash to the server and gets the verdict back: "ok" or "bad". The accepted
     * list stays on the server. Returns null when the server cannot be reached.
     */
    public static String integrityCheck(android.content.Context ctx, String deviceId,
                                        String apkHash, String sigFp, String version) {
        try {
            JSONObject body = new JSONObject();
            body.put("p_device", deviceId == null ? "" : deviceId);
            body.put("p_hash", apkHash == null ? "" : apkHash);
            body.put("p_sig", sigFp == null ? "" : sigFp);
            body.put("p_version", version == null ? "" : version);
            String raw = rpc(ctx, SupabaseConfig.ANON_KEY, "app_integrity_check", body);
            String verdict = raw == null ? "" : raw.trim().replace("\"", "");
            return verdict.isEmpty() ? null : verdict;
        } catch (Exception e) {
            return null;
        }
    }

    /** Tamper reports (main owner only). Rows: device_id, apk_hash, sig_fp, version, created_at. */
    public static java.util.List<String[]> adminTamperLog(android.content.Context ctx)
            throws IOException {
        String raw = adminRpc(ctx, "app_admin_tamper_log", new JSONObject());
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        try {
            org.json.JSONArray array = new org.json.JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                org.json.JSONObject o = array.getJSONObject(i);
                rows.add(new String[]{
                        o.optString("device_id", ""),
                        o.optString("apk_hash", ""),
                        o.optString("sig_fp", ""),
                        o.optString("version", ""),
                        o.optString("created_at", "")});
            }
        } catch (org.json.JSONException e) {
            throw new IOException("Unexpected tamper log", e);
        }
        return rows;
    }

    /** Every debug-menu open (main owner only). Rows: actor, device_id, created_at. */
    public static java.util.List<String[]> adminDebugLog(android.content.Context ctx)
            throws IOException {
        String raw = adminRpc(ctx, "app_admin_debug_log", new JSONObject());
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        try {
            org.json.JSONArray array = new org.json.JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                org.json.JSONObject o = array.getJSONObject(i);
                rows.add(new String[]{
                        o.optString("actor", ""),
                        o.optString("device_id", ""),
                        o.optString("created_at", "")});
            }
        } catch (org.json.JSONException e) {
            throw new IOException("Unexpected debug log", e);
        }
        return rows;
    }

    /** Every device ban (main owner only). Rows: device_id, reason, active, banned_by, created_at, expires_at. */
    public static java.util.List<String[]> adminListBans(android.content.Context ctx)
            throws IOException {
        String raw = adminRpc(ctx, "app_admin_list_bans", new JSONObject());
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        try {
            org.json.JSONArray array = new org.json.JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                org.json.JSONObject o = array.getJSONObject(i);
                rows.add(new String[]{
                        o.optString("device_id", ""),
                        o.optString("reason", ""),
                        String.valueOf(o.optBoolean("active", true)),
                        o.optString("banned_by", ""),
                        o.optString("created_at", ""),
                        o.optString("expires_at", "")});
            }
        } catch (org.json.JSONException e) {
            throw new IOException("Unexpected ban list", e);
        }
        return rows;
    }

    /** Bans a device. days <= 0 means no expiry. */
    public static void adminSetBan(android.content.Context ctx, String deviceId, String reason,
                                   int days) throws IOException {
        try {
            JSONObject body = new JSONObject();
            body.put("p_device", deviceId);
            body.put("p_reason", reason == null ? "" : reason);
            body.put("p_days", days);
            adminRpc(ctx, "app_admin_set_ban", body);
        } catch (org.json.JSONException e) {
            throw new IOException("Could not build the request", e);
        }
    }

    public static void adminRemoveBan(android.content.Context ctx, String deviceId)
            throws IOException {
        try {
            JSONObject body = new JSONObject();
            body.put("p_device", deviceId);
            adminRpc(ctx, "app_admin_remove_ban", body);
        } catch (org.json.JSONException e) {
            throw new IOException("Could not build the request", e);
        }
    }

    /** Adds or removes a name from a server list (admin_emails / premium_emails / allowed_emails). */
    public static void adminSetList(android.content.Context ctx, String key, String name,
                                    boolean on) throws IOException {
        try {
            JSONObject body = new JSONObject();
            body.put("p_key", key);
            body.put("p_name", name);
            body.put("p_on", on);
            adminRpc(ctx, "app_admin_set_list", body);
        } catch (org.json.JSONException e) {
            throw new IOException("Could not build the request", e);
        }
    }

    /** POSTs to a Supabase RPC with the user's own session token. */
    private static String rpc(android.content.Context ctx, String token, String fn,
                              JSONObject body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(
                SupabaseConfig.URL + "/rest/v1/rpc/" + fn).openConnection();
        c.setRequestMethod("POST");
        c.setRequestProperty("apikey", SupabaseConfig.ANON_KEY);
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("Content-Type", "application/json");
        c.setDoOutput(true);
        c.setConnectTimeout(60000);
        c.setReadTimeout(60000);
        try (OutputStream out = c.getOutputStream()) {
            out.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        java.io.InputStream stream = code >= 400 ? c.getErrorStream() : c.getInputStream();
        StringBuilder sb = new StringBuilder();
        if (stream != null) {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line);
                }
            }
        }
        if (code >= 400) {
            throw new IOException("Not allowed (" + code + ")");
        }
        return sb.toString();
    }

    /** True when this username/password account has premium (checked server-side). */
    public static boolean premiumFor(android.content.Context ctx, String username, String password) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(SupabaseConfig.URL
                    + "/rest/v1/rpc/app_premium").openConnection();
            c.setRequestMethod("POST");
            c.setRequestProperty("apikey", SupabaseConfig.ANON_KEY);
            c.setRequestProperty("Content-Type", "application/json");
            c.setDoOutput(true);
            try (OutputStream out = c.getOutputStream()) {
                JSONObject body = new JSONObject();
                body.put("p_username", username);
                body.put("p_password", password);
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (c.getResponseCode() >= 400) {
                return false;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line);
                }
            }
            return "true".equals(sb.toString().trim());
        } catch (Exception e) {
            return false;
        }
    }

    public static void signOut(android.content.Context ctx) {
        Session.clear(ctx);
    }

    private SupabaseAuth() {
    }
}

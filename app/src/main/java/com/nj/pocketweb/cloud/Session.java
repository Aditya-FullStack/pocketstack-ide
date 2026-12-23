package com.nj.pocketweb.cloud;

import android.content.Context;
import android.content.SharedPreferences;

/** Holds the Supabase session (access token, refresh token, user) in app-private storage. */
public final class Session {

    private static final String PREFS = "cloud_session";

    public static String accessToken(Context ctx) {
        return prefs(ctx).getString("access_token", null);
    }

    public static String refreshToken(Context ctx) {
        return prefs(ctx).getString("refresh_token", null);
    }

    public static String userId(Context ctx) {
        return prefs(ctx).getString("user_id", null);
    }

    public static String email(Context ctx) {
        return prefs(ctx).getString("email", null);
    }

    public static boolean isSignedIn(Context ctx) {
        return accessToken(ctx) != null && userId(ctx) != null;
    }

    public static void save(Context ctx, String access, String refresh, String userId, String email) {
        prefs(ctx).edit()
                .putString("access_token", access)
                .putString("refresh_token", refresh)
                .putString("user_id", userId)
                .putString("email", email)
                .apply();
    }

    public static void clear(Context ctx) {
        prefs(ctx).edit().clear().apply();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private Session() {
    }
}

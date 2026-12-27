package com.nj.pocketweb.auth;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Locale;

/**
 * Local session record. Signing in itself happens through Google (cloud.SupabaseAuth); this class
 * only remembers who is signed in on this device and who the allowed accounts are.
 */
public final class AuthStore {

    private static final String PREFS = "auth";
    private static final String KEY_USER = "signed_in_user";
    private static final String KEY_OWNER = "signed_in_owner";
    private static final String KEY_SECRET = "signed_in_secret";
    private static final String KEY_OWNER_ACCOUNT = "owner_account";

    /** Fallback allow-list used until the server list has been fetched. */
    private static final String[] ALLOWED_EMAILS = {"njgroups.business@gmail.com"};

    public static final String DEFAULT_OWNER = "NJ Groups";

    private AuthStore() {
    }

    /** True when this email is on the server allow-list (or the built-in one). */
    public static boolean isAllowed(Context ctx, String email) {
        if (email == null) {
            return false;
        }
        if (com.nj.pocketweb.cloud.RemoteConfig.isAllowed(ctx, email)) {
            return true;
        }
        String clean = email.trim().toLowerCase(Locale.US);
        for (String allowed : ALLOWED_EMAILS) {
            if (allowed.equals(clean)) {
                return true;
            }
        }
        return false;
    }

    public static void signIn(Context ctx, String email) {
        signIn(ctx, email, ownerFor(email));
    }

    /** Stores the session with the owner returned by the server (the signed-in username). */
    public static void signIn(Context ctx, String email, String owner) {
        prefs(ctx).edit()
                .putString(KEY_USER, email)
                .putString(KEY_OWNER, owner == null || owner.trim().isEmpty()
                        ? ownerFor(email) : owner.trim())
                .apply();
    }

    /** The owner of a project is the account that signed in (username or Google email). */
    public static String ownerFor(String email) {
        if (email == null) {
            return DEFAULT_OWNER;
        }
        return email.trim();
    }

    public static String currentOwner(Context ctx) {
        String owner = prefs(ctx).getString(KEY_OWNER, null);
        if (owner != null) {
            return owner;
        }
        String user = currentUser(ctx);
        return user == null ? null : ownerFor(user);
    }

    public static String currentUser(Context ctx) {
        return prefs(ctx).getString(KEY_USER, null);
    }

    public static boolean isSignedIn(Context ctx) {
        return currentUser(ctx) != null;
    }

    /**
     * Premium comes from the server lists only: the owner list (admin_emails) or the premium
     * list (premium_emails). No local flag - signed out means no premium.
     */
    public static boolean isPremium(Context ctx) {
        // Debug menu switch: a local-only override, nothing on the server changes.
        if (com.nj.pocketweb.settings.Settings.debugPremium(ctx)) {
            return true;
        }
        String user = currentUser(ctx);
        if (user == null) {
            return false;
        }
        return isOwnerAccount(ctx)
                || com.nj.pocketweb.cloud.RemoteConfig.isPremiumEmail(ctx, user);
    }

    /** True when the signed-in account (Google email or username) is on the server owner list. */
    public static boolean isOwnerAccount(Context ctx) {
        String user = currentUser(ctx);
        return user != null && com.nj.pocketweb.cloud.RemoteConfig.isAdminEmail(ctx, user);
    }

    /** Remembers the password of the owner username login (used for the admin server calls). */
    public static void setSecret(Context ctx, String secret) {
        prefs(ctx).edit().putString(KEY_SECRET, secret).apply();
    }

    public static String secret(Context ctx) {
        return prefs(ctx).getString(KEY_SECRET, null);
    }

    public static void signOut(Context ctx) {
        prefs(ctx).edit().remove(KEY_USER).remove(KEY_OWNER)
                .remove(KEY_SECRET).remove("premium").remove(KEY_OWNER_ACCOUNT).apply();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

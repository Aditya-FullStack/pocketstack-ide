package com.nj.pocketweb.auth;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;

/**
 * Local session record. Signing in itself happens through Google (cloud.SupabaseAuth); this class
 * only remembers who is signed in on this device and who the allowed accounts are.
 */
public final class AuthStore {

    private static final String PREFS = "auth";
    private static final String KEY_USER = "signed_in_user";
    private static final String KEY_OWNER = "signed_in_owner";

    /** Accounts allowed to sign in while the feature is in limited rollout. */
    private static final String[] ALLOWED_EMAILS = {"njgroups.business@gmail.com"};

    public static final String DEFAULT_OWNER = "NJ Groups";

    private AuthStore() {
    }

    // ---- local account (created on this device, no credential is embedded in the APK) ----------

    /**
     * Signs in with the device account. The first time, the username and password become the
     * account for this phone; after that the same pair is required. Only a salted hash is kept.
     */
    public static boolean localSignIn(Context ctx, String username, String password) {
        if (username == null || password == null) {
            return false;
        }
        String user = username.trim();
        if (user.isEmpty() || password.isEmpty()) {
            return false;
        }
        SharedPreferences prefs = prefs(ctx);
        String storedUser = prefs.getString("local_user", null);
        if (storedUser == null) {
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            prefs.edit()
                    .putString("local_user", user)
                    .putString("local_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                    .putString("local_hash", Base64.encodeToString(hash(salt, user, password),
                            Base64.NO_WRAP))
                    .apply();
            signIn(ctx, user);
            return true;
        }
        if (!storedUser.equalsIgnoreCase(user)) {
            return false;
        }
        String saltB64 = prefs.getString("local_salt", null);
        String hashB64 = prefs.getString("local_hash", null);
        if (saltB64 == null || hashB64 == null) {
            return false;
        }
        byte[] expected = Base64.decode(hashB64, Base64.DEFAULT);
        byte[] actual = hash(Base64.decode(saltB64, Base64.DEFAULT), storedUser, password);
        if (!MessageDigest.isEqual(expected, actual)) {
            return false;
        }
        signIn(ctx, storedUser);
        return true;
    }

    private static byte[] hash(byte[] salt, String username, String password) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt);
            digest.update(username.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(password.getBytes(StandardCharsets.UTF_8));
            return digest.digest();
        } catch (Exception e) {
            return new byte[0];
        }
    }

    /** True when this email is part of the limited rollout. */
    public static boolean isAllowed(String email) {
        if (email == null) {
            return false;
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
        prefs(ctx).edit()
                .putString(KEY_USER, email)
                .putString(KEY_OWNER, ownerFor(email))
                .apply();
    }

    public static String ownerFor(String email) {
        if (email == null) {
            return DEFAULT_OWNER;
        }
        String clean = email.trim();
        return isAllowed(clean) ? DEFAULT_OWNER : clean;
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

    public static void signOut(Context ctx) {
        prefs(ctx).edit().remove(KEY_USER).remove(KEY_OWNER).apply();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

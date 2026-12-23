package com.nj.pocketweb.auth;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Credential check for the (currently offline) account.
 *
 * <p>The default account is not stored as text: the APK holds a random salt and
 * {@code SHA-256(salt + username + NUL + password)}. Sign-in hashes what was typed and compares
 * digests, so the password never appears in the binary.
 *
 * <p>When a real backend exists, {@link RemoteAuth} can replace {@link #verify} without touching
 * the UI. Note that any credential embedded in an APK can be extracted by someone who reverse
 * engineers it - hashing only stops casual reading.
 */
public final class AuthStore {

    private static final String SALT_B64 = "K6UGXmpZEu/i5U4kDrEYyg==";
    private static final String HASH_B64 = "iXjctu/GizeMMk6y39w2wBv7i9kaTOTH/EGCmBrvNwU=";

    private static final String PREFS = "auth";
    private static final String KEY_USER = "signed_in_user";
    private static final String KEY_OWNER = "signed_in_owner";

    /** Username of the built-in account. */
    private static final String BUILTIN_USER = "pocketweb";

    /** Owner attribute of the built-in account; later used to attribute published projects. */
    public static final String DEFAULT_OWNER = "NJ Groups";

    private AuthStore() {
    }

    /** Optional future backend; null means "use the embedded account". */
    public interface RemoteAuth {
        boolean signIn(String username, String password);
    }

    public static boolean verify(String username, String password) {
        if (username == null || password == null) {
            return false;
        }
        try {
            byte[] salt = Base64.decode(SALT_B64, Base64.DEFAULT);
            byte[] expected = Base64.decode(HASH_B64, Base64.DEFAULT);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt);
            digest.update(username.trim().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(password.getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(expected, digest.digest());
        } catch (Exception e) {
            return false;
        }
    }

    public static void signIn(Context ctx, String username) {
        prefs(ctx).edit()
                .putString(KEY_USER, username)
                .putString(KEY_OWNER, ownerFor(username))
                .apply();
    }

    /** Owner of an account: the embedded default owner for the built-in account. */
    public static String ownerFor(String username) {
        if (username == null) {
            return DEFAULT_OWNER;
        }
        String clean = username.trim();
        return clean.equalsIgnoreCase(BUILTIN_USER) || clean.equalsIgnoreCase(DEFAULT_OWNER)
                ? DEFAULT_OWNER : clean;
    }

    public static String currentOwner(Context ctx) {
        String owner = prefs(ctx).getString(KEY_OWNER, null);
        if (owner != null) {
            return owner;
        }
        String user = currentUser(ctx);
        return user == null ? null : ownerFor(user);
    }

    public static void signOut(Context ctx) {
        prefs(ctx).edit().remove(KEY_USER).remove(KEY_OWNER).apply();
    }

    public static String currentUser(Context ctx) {
        return prefs(ctx).getString(KEY_USER, null);
    }

    public static boolean isSignedIn(Context ctx) {
        return currentUser(ctx) != null;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

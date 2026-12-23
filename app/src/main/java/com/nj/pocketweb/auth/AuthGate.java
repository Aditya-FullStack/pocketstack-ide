package com.nj.pocketweb.auth;

import android.app.Activity;
import android.content.Intent;

import androidx.appcompat.app.AlertDialog;

/**
 * Everything that touches the network under your name needs an account: cloud backup, publishing
 * to the store, and premium. The editor and the local server never do.
 */
public final class AuthGate {

    private AuthGate() {
    }

    /** @return true when signed in; otherwise shows a sign-in prompt and returns false. */
    public static boolean requireSignIn(Activity activity, String feature) {
        if (AuthStore.currentUser(activity) != null) {
            return true;
        }
        new AlertDialog.Builder(activity)
                .setTitle("Sign in required")
                .setMessage(feature + " needs an account. Sign in to continue.")
                .setPositiveButton("Sign in", (d, w) ->
                        activity.startActivity(new Intent(activity, SignInActivity.class)))
                .setNegativeButton("Not now", null)
                .show();
        return false;
    }
}

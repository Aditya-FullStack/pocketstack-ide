package com.nj.pocketweb;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * A stable id for this phone, used for device-level bans.
 *
 * <p>It is built from ANDROID_ID (which belongs to the device + app signing key, not to the app
 * data) and kept in a private preference as a fallback, so clearing the app data or reinstalling
 * does not give a new id.
 */
public final class DeviceId {

    private static final String PREFS = "device_id";
    private static final String KEY = "id";

    private DeviceId() {
    }

    public static String get(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String stored = prefs.getString(KEY, null);
        if (stored != null && !stored.isEmpty()) {
            return stored;
        }
        String id;
        try {
            String androidId = Settings.Secure.getString(ctx.getContentResolver(),
                    Settings.Secure.ANDROID_ID);
            id = hash(androidId == null || androidId.isEmpty() ? "unknown" : androidId);
        } catch (Exception e) {
            id = hash("unknown");
        }
        prefs.edit().putString(KEY, id).apply();
        return id;
    }

    private static String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.substring(0, 32);
        } catch (Exception e) {
            return String.valueOf(value.hashCode());
        }
    }
}

package com.nj.pocketweb;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Device-id ban gate.
 *
 * <p>Every app start asks the server whether this device id is banned. The answer is also written
 * to a small file in the app's private folder ({@code banned.txt}) as "banned" or "unbanned".
 * The file is a record only - the server is asked again on every start, banned or not.
 */
public final class BanGate {

    public static final String FILE_NAME = "banned.txt";
    private static final String BANNED = "banned";
    private static final String UNBANNED = "unbanned";

    private BanGate() {
    }

    public static File file(Context ctx) {
        return new File(ctx.getFilesDir(), FILE_NAME);
    }

    /** The last answer the server gave, or false when the file does not exist yet. */
    public static boolean isBannedLocally(Context ctx) {
        try {
            File f = file(ctx);
            if (!f.isFile()) {
                return false;
            }
            byte[] data = new byte[(int) f.length()];
            int read;
            try (FileInputStream in = new FileInputStream(f)) {
                read = in.read(data);
            }
            String text = new String(data, 0, Math.max(read, 0), StandardCharsets.UTF_8).trim();
            return BANNED.equalsIgnoreCase(text);
        } catch (Exception e) {
            return false;
        }
    }

    private static void write(Context ctx, boolean banned) {
        try (FileOutputStream out = new FileOutputStream(file(ctx))) {
            out.write((banned ? BANNED : UNBANNED).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            // The file is a record; a failed write must not block the app.
        }
    }

    /**
     * Blocking: asks the server whether this device id is banned, writes the answer to
     * banned.txt and returns it. Never throws.
     */
    public static boolean checkNow(Context ctx) {
        boolean banned;
        try {
            banned = com.nj.pocketweb.cloud.SupabaseAuth.deviceBanned(ctx,
                    DeviceId.get(ctx));
        } catch (Exception e) {
            banned = false;
        }
        write(ctx, banned);
        return banned;
    }
}

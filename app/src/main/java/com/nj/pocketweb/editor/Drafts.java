package com.nj.pocketweb.editor;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Auto-save drafts: a copy of the text as it was last typed, kept in the app's own folder so an
 * editor crash or a killed app does not lose the unsaved work. The draft is dropped as soon as
 * the file is really saved.
 */
public final class Drafts {

    private Drafts() {
    }

    private static File dir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "drafts");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    private static File draftFile(Context ctx, File target) {
        return new File(dir(ctx), key(target) + ".txt");
    }

    private static String key(File target) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(target.getAbsolutePath()
                    .getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.substring(0, 24);
        } catch (Exception e) {
            return String.valueOf(target.getAbsolutePath().hashCode());
        }
    }

    /** Saves a draft. Never throws: a failed draft is not worth interrupting the typing. */
    public static void save(Context ctx, File target, String text) {
        try {
            File file = draftFile(ctx, target);
            java.io.FileOutputStream out = new java.io.FileOutputStream(file);
            try {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            } finally {
                out.close();
            }
        } catch (IOException ignored) {
            // Drafts are best effort.
        }
    }

    /** The draft for this file, or null when there is none. */
    public static String read(Context ctx, File target) {
        File file = draftFile(ctx, target);
        if (!file.isFile() || file.length() == 0) {
            return null;
        }
        try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
            byte[] data = new byte[(int) file.length()];
            int read = in.read(data);
            return new String(data, 0, Math.max(read, 0), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    public static void clear(Context ctx, File target) {
        //noinspection ResultOfMethodCallIgnored
        draftFile(ctx, target).delete();
    }
}

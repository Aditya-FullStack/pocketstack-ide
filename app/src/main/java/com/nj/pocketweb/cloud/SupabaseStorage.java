package com.nj.pocketweb.cloud;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Project backups in Supabase Storage. Objects are stored per user
 * ({@code <user_id>/<project>.zip}) and row level security keeps them private.
 */
public final class SupabaseStorage {

    public static final String BUCKET = "backups";

    /** Uploads a file; returns the object path. */
    public static String upload(Context ctx, File file, String objectName) throws IOException {
        String userId = Session.userId(ctx);
        String token = Session.accessToken(ctx);
        if (userId == null || token == null) {
            throw new IOException("Sign in first");
        }
        String path = userId + "/" + objectName;
        HttpURLConnection c = (HttpURLConnection) new URL(SupabaseConfig.URL
                + "/storage/v1/object/" + BUCKET + "/" + path).openConnection();
        c.setRequestMethod("POST");
        c.setRequestProperty("apikey", SupabaseConfig.ANON_KEY);
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("Content-Type", "application/zip");
        c.setRequestProperty("x-upsert", "true");
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode((int) file.length());
        try (InputStream in = new FileInputStream(file); OutputStream out = c.getOutputStream()) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
        }
        int code = c.getResponseCode();
        if (code >= 400) {
            throw new IOException("Upload failed: HTTP " + code + " " + error(c));
        }
        return path;
    }

    /** Downloads an object into {@code dest}. */
    public static void download(Context ctx, String objectPath, File dest) throws IOException {
        String token = Session.accessToken(ctx);
        HttpURLConnection c = (HttpURLConnection) new URL(SupabaseConfig.URL
                + "/storage/v1/object/" + BUCKET + "/" + objectPath).openConnection();
        c.setRequestProperty("apikey", SupabaseConfig.ANON_KEY);
        if (token != null) {
            c.setRequestProperty("Authorization", "Bearer " + token);
        }
        if (c.getResponseCode() >= 400) {
            throw new IOException("Download failed: HTTP " + c.getResponseCode());
        }
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(dest)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
        }
    }

    private static String error(HttpURLConnection c) {
        try (InputStream in = c.getErrorStream()) {
            if (in == null) {
                return "";
            }
            byte[] data = new byte[Math.min(in.available(), 400)];
            int n = in.read(data);
            return n > 0 ? new String(data, 0, n, StandardCharsets.UTF_8) : "";
        } catch (Exception e) {
            return "";
        }
    }

    private SupabaseStorage() {
    }
}

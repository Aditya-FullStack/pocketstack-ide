package com.pocketstack.ide.project;

import com.pocketstack.ide.storage.Storage;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Project folders live in app-specific external storage so no storage permission is needed
 * on Android 11+.
 */
public final class ProjectStore {

    private static final String TAG = "ProjectStore";
    public static final String CONFIG = "project.json";

    private ProjectStore() {
    }

    /** {@code /sdcard/PocketStack} when storage access is granted, app storage otherwise. */
    /** Logs land in PocketStack/logs so they can be read from any file manager. */
    public static File logsRoot(Context ctx) {
        File root = new File(Storage.ensureRoot(ctx), "logs");
        if (!root.exists() && !root.mkdirs()) {
            Log.w(TAG, "Could not create logs root: " + root);
        }
        return root;
    }

    /** Everything configurable lives next to the projects: PocketStack/config/. */
    public static File configRoot(Context ctx) {
        File root = new File(Storage.ensureRoot(ctx), "config");
        if (!root.exists() && !root.mkdirs()) {
            Log.w(TAG, "Could not create config root: " + root);
        }
        return root;
    }

    /** Projects live in PocketStack/projects; cache and config sit next to it. */
    public static File projectsRoot(Context ctx) {
        File root = new File(Storage.ensureRoot(ctx), "projects");
        if (!root.exists() && !root.mkdirs()) {
            Log.w(TAG, "Could not create projects root: " + root);
        }
        migrateOldLayout(ctx, Storage.ensureRoot(ctx), root);
        return root;
    }

    /** One-time move of project folders that used to sit directly in PocketStack/. */
    private static void migrateOldLayout(Context ctx, File storageRoot, File projectsRoot) {
        if (ctx.getSharedPreferences("layout", Context.MODE_PRIVATE)
                .getBoolean("projects_moved", false)) {
            return;
        }
        File[] children = storageRoot.listFiles();
        if (children != null) {
            for (File child : children) {
                if (!child.isDirectory() || child.equals(projectsRoot)) {
                    continue;
                }
                String name = child.getName().toLowerCase(java.util.Locale.US);
                if (RESERVED.contains(name) || name.startsWith(".")) {
                    continue;
                }
                if (!new File(child, CONFIG).isFile()) {
                    continue;
                }
                File target = new File(projectsRoot, child.getName());
                if (target.exists()) {
                    continue;
                }
                if (!child.renameTo(target)) {
                    Log.w(TAG, "Could not move project " + child + " to " + target);
                }
            }
        }
        ctx.getSharedPreferences("layout", Context.MODE_PRIVATE).edit()
                .putBoolean("projects_moved", true).apply();
    }

    /** True when another project already uses this display name (case-insensitive). */
    public static boolean nameExists(Context ctx, String name) {
        return nameExists(ctx, name, null);
    }

    public static boolean nameExists(Context ctx, String name, Project except) {
        if (name == null || name.trim().isEmpty()) {
            return false;
        }
        String wanted = name.trim();
        for (Project p : list(ctx)) {
            if (except != null && p.dir.equals(except.dir)) {
                continue;
            }
            if (p.name.equalsIgnoreCase(wanted)) {
                return true;
            }
        }
        return false;
    }

    /** Folders under PocketStack/ that belong to the app, not to the user. */
    private static final java.util.Set<String> RESERVED =
            new java.util.HashSet<>(Arrays.asList("cache", "config", "logs", "php", "trash",
                    "projects"));

    public static List<Project> list(Context ctx) {
        List<Project> out = new ArrayList<>();
        File root = projectsRoot(ctx);
        File[] children = root.listFiles();
        if (children == null) {
            return out;
        }
        Arrays.sort(children, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File child : children) {
            if (!child.isDirectory()) {
                continue;
            }
            String name = child.getName();
            if (RESERVED.contains(name.toLowerCase(java.util.Locale.US)) || name.startsWith(".")) {
                continue;
            }
            // A real project always has project.json; anything else is not a project folder.
            if (!new File(child, CONFIG).isFile()) {
                continue;
            }
            out.add(load(child));
        }
        return out;
    }

    public static Project load(File dir) {
        File cfg = new File(dir, CONFIG);
        if (!cfg.isFile()) {
            return new Project(dir, dir.getName(), Project.TYPE_HTML,
                    Project.defaultEntryFor(Project.TYPE_HTML), 8080);
        }
        try (FileInputStream in = new FileInputStream(cfg)) {
            byte[] buf = new byte[(int) cfg.length()];
            int read = in.read(buf);
            String text = new String(buf, 0, Math.max(read, 0), StandardCharsets.UTF_8);
            return Project.fromJson(dir, new JSONObject(text));
        } catch (Exception e) {
            Log.w(TAG, "Bad project.json in " + dir, e);
            return new Project(dir, dir.getName(), Project.TYPE_HTML,
                    Project.defaultEntryFor(Project.TYPE_HTML), 8080);
        }
    }

    public static void save(Project p) throws IOException {
        String json;
        try {
            json = p.toJson().toString(2);
        } catch (org.json.JSONException e) {
            json = p.toJson().toString();
        }
        writeText(new File(p.dir, CONFIG), json);
    }

    public static Project create(Context ctx, String name, String type) throws IOException {
        String display = name == null ? "" : name.trim();
        if (display.isEmpty()) {
            throw new IOException("Give the project a name");
        }
        if (nameExists(ctx, display)) {
            throw new IOException("A project called \"" + display + "\" already exists - pick another name");
        }
        File dir = new File(projectsRoot(ctx), sanitize(display));
        if (dir.exists()) {
            throw new IOException("A project folder called \"" + dir.getName() + "\" already exists");
        }
        if (!dir.mkdirs()) {
            throw new IOException("Could not create project directory: " + dir
                    + " - check storage access");
        }
        String owner = com.pocketstack.ide.auth.AuthStore.currentOwner(ctx);
        Project p = new Project(dir, display, type,
                Project.defaultEntryFor(type),
                owner == null ? com.pocketstack.ide.auth.AuthStore.DEFAULT_OWNER : owner,
                Project.defaultPortFor(type));
        Templates.scaffold(ctx, p);
        save(p);
        return p;
    }

    /** Moves a file inside the project; refuses to overwrite an existing file. */
    public static void renameFile(Project p, File from, String newRelativePath) throws IOException {
        File to = new File(p.dir, newRelativePath);
        if (to.exists()) {
            throw new IOException("\"" + newRelativePath + "\" already exists");
        }
        File parent = to.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Could not create " + parent.getName());
        }
        if (!from.renameTo(to)) {
            throw new IOException("Could not rename " + from.getName());
        }
    }

    public static void delete(Project p) {
        deleteRecursive(p.dir);
    }

    public static void deleteRecursive(File f) {
        if (f == null || !f.exists()) {
            return;
        }
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) {
                deleteRecursive(k);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    /** Every regular file in the project, relative paths, sorted, config excluded. */
    public static List<String> files(Project p) {
        List<String> out = new ArrayList<>();
        collect(p.dir, p.dir, out);
        Collections.sort(out);
        return out;
    }

    private static void collect(File root, File at, List<String> out) {
        File[] kids = at.listFiles();
        if (kids == null) {
            return;
        }
        for (File k : kids) {
            if (k.isDirectory()) {
                collect(root, k, out);
            } else {
                String rel = root.toURI().relativize(k.toURI()).getPath();
                if (!CONFIG.equals(rel)) {
                    out.add(rel);
                }
            }
        }
    }

    public static String readText(File f) throws IOException {
        if (!f.isFile()) {
            return "";
        }
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int read = in.read(buf);
            return new String(buf, 0, Math.max(read, 0), StandardCharsets.UTF_8);
        }
    }

    public static void writeText(File f, String text) throws IOException {
        File parent = f.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Could not create " + parent);
        }
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    public static void copyStream(InputStream in, File dst) throws IOException {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Could not create " + parent);
        }
        try (FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
    }

    public static String sanitize(String name) {
        String s = name == null ? "" : name.trim().replaceAll("[^A-Za-z0-9._-]", "-");
        s = s.replaceAll("-{2,}", "-");
        if (s.isEmpty()) {
            s = "project";
        }
        return s;
    }
}

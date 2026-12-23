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

    /** Marks a project as just opened (drives the recent-first ordering). */
    public static void touch(Project p) {
        p.lastOpened = System.currentTimeMillis();
        try {
            save(p);
        } catch (IOException ignored) {
            // Not fatal: ordering is cosmetic.
        }
    }

    /** Copies a project folder under a new, unique name. */
    public static Project duplicate(Context ctx, Project source) throws IOException {
        String base = source.name + " copy";
        String name = base;
        int n = 2;
        while (nameExists(ctx, name)) {
            name = base + " " + n++;
        }
        File target = new File(projectsRoot(ctx), sanitize(name));
        if (target.exists()) {
            throw new IOException("A folder called " + target.getName() + " already exists");
        }
        copyTree(source.dir, target);
        Project copy = load(target);
        copy.name = name;
        save(copy);
        return copy;
    }

    /** Zips the project into PocketStack/Exports/<name>.zip and returns the file. */
    public static File exportZip(Context ctx, Project p) throws IOException {
        File outDir = new File(Storage.ensureRoot(ctx), "Exports");
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw new IOException("Cannot create " + outDir);
        }
        File out = new File(outDir, sanitize(p.name) + ".zip");
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(
                new java.io.BufferedOutputStream(new java.io.FileOutputStream(out)))) {
            zipTree(p.dir, p.dir, zip);
        }
        return out;
    }

    /** Imports a zip as a new project; returns the project that was created. */
    public static Project importZip(Context ctx, java.io.InputStream in, String suggestedName)
            throws IOException {
        String base = suggestedName == null || suggestedName.trim().isEmpty()
                ? "imported" : suggestedName.trim();
        String name = base;
        int n = 2;
        while (nameExists(ctx, name)) {
            name = base + " " + n++;
        }
        File target = new File(projectsRoot(ctx), sanitize(name));
        if (!target.mkdirs()) {
            throw new IOException("Cannot create " + target);
        }
        try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(in)) {
            java.util.zip.ZipEntry entry;
            byte[] buffer = new byte[64 * 1024];
            while ((entry = zip.getNextEntry()) != null) {
                File out = new File(target, entry.getName());
                String canonical = out.getCanonicalPath();
                if (!canonical.startsWith(target.getCanonicalPath())) {
                    continue;
                }
                if (entry.isDirectory()) {
                    //noinspection ResultOfMethodCallIgnored
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null && !parent.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                }
                try (java.io.FileOutputStream fileOut = new java.io.FileOutputStream(out)) {
                    int read;
                    while ((read = zip.read(buffer)) > 0) {
                        fileOut.write(buffer, 0, read);
                    }
                }
            }
        }
        if (!new File(target, CONFIG).isFile()) {
            // A zip without project.json still becomes a usable project.
            Project created = new Project(target, name, Project.TYPE_HTML,
                    Project.defaultEntryFor(Project.TYPE_HTML), defaultOwner(ctx),
                    System.currentTimeMillis(), Project.defaultPortFor(Project.TYPE_HTML));
            save(created);
            return created;
        }
        Project imported = load(target);
        imported.name = name;
        save(imported);
        return imported;
    }

    private static String defaultOwner(Context ctx) {
        String owner = com.pocketstack.ide.auth.AuthStore.currentOwner(ctx);
        return owner == null ? com.pocketstack.ide.auth.AuthStore.DEFAULT_OWNER : owner;
    }

    private static void copyTree(File from, File to) throws IOException {
        if (!to.exists() && !to.mkdirs()) {
            throw new IOException("Cannot create " + to);
        }
        File[] children = from.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            File target = new File(to, child.getName());
            if (child.isDirectory()) {
                copyTree(child, target);
            } else {
                try (java.io.InputStream in = new java.io.FileInputStream(child);
                     java.io.OutputStream out = new java.io.FileOutputStream(target)) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                    }
                }
            }
        }
    }

    private static void zipTree(File root, File dir, java.util.zip.ZipOutputStream zip)
            throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.getName().equals(".pylibs") || child.getName().equals("node_modules")) {
                continue;
            }
            if (child.isDirectory()) {
                zipTree(root, child, zip);
            } else {
                String path = root.toURI().relativize(child.toURI()).getPath();
                zip.putNextEntry(new java.util.zip.ZipEntry(path));
                try (java.io.InputStream in = new java.io.FileInputStream(child)) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        zip.write(buffer, 0, read);
                    }
                }
                zip.closeEntry();
            }
        }
    }

    /** Text extensions that are safe to search/replace. */
    private static boolean isText(String name) {
        String lower = name.toLowerCase(java.util.Locale.US);
        for (String ext : new String[]{".html", ".htm", ".css", ".js", ".mjs", ".json", ".php",
                ".py", ".txt", ".md", ".xml", ".svg", ".yml", ".yaml", ".env", ".ini", ".conf"}) {
            if (lower.endsWith(ext)) {
                return true;
            }
        }
        return lower.equals(".htaccess");
    }

    /** Counts (and optionally applies) a find/replace across every text file in the project. */
    public static int[] searchReplace(Project p, String query, String replacement, boolean apply)
            throws IOException {
        int files = 0;
        int hits = 0;
        java.util.List<File> all = new java.util.ArrayList<>();
        collectFiles(p.dir, all);
        for (File file : all) {
            if (!isText(file.getName()) || file.length() > 2 * 1024 * 1024) {
                continue;
            }
            String text = readText(file);
            if (!text.contains(query)) {
                continue;
            }
            int count = 0;
            int index = 0;
            while ((index = text.indexOf(query, index)) >= 0) {
                count++;
                index += query.length();
            }
            files++;
            hits += count;
            if (apply) {
                writeText(file, text.replace(query, replacement));
            }
        }
        return new int[]{files, hits};
    }

    private static void collectFiles(File dir, java.util.List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            String name = child.getName();
            if (name.equals("node_modules") || name.equals(".pylibs") || name.startsWith(".")) {
                continue;
            }
            if (child.isDirectory()) {
                collectFiles(child, out);
            } else {
                out.add(child);
            }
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
                System.currentTimeMillis(),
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

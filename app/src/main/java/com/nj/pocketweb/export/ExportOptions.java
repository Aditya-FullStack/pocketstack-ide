package com.nj.pocketweb.export;

import java.util.Locale;

/** Everything the user can set before an APK is built from a project. */
public final class ExportOptions {

    public String appName = "";
    public String packageName = "";
    public String versionName = "1.0.0";
    public int versionCode = 1;
    public String homepage = "index.html";
    public String titleBarColor = "#3F51B5";
    public String rotation = "auto";        // auto | portrait | landscape
    public boolean fullscreen = false;
    public boolean hideTitleBar = false;
    public boolean allowLongPress = true;
    public boolean showLoading = true;
    public boolean allowZoom = true;
    public boolean pcMode = false;
    public boolean mediaAutoplay = false;
    public boolean swipeRefresh = true;
    public boolean allowCamera = false;
    public boolean allowMicrophone = false;

    public static ExportOptions forProject(String projectName, String entryFile) {
        ExportOptions o = new ExportOptions();
        o.appName = projectName;
        o.packageName = packageFor(projectName);
        o.homepage = entryFile == null ? "index.html" : entryFile;
        return o;
    }

    public static String packageFor(String name) {
        String slug = name == null ? "" : name.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
        if (slug.isEmpty()) {
            slug = "app";
        }
        if (Character.isDigit(slug.charAt(0))) {
            slug = "p" + slug;
        }
        return "com.nj.pocketweb.export." + slug;
    }

    /** Written into the exported APK as assets/pocketweb.json; the template reads it on start. */
    public String toJson() {
        return "{"
                + "\"homepage\":\"" + esc(homepage) + "\","
                + "\"titleBarColor\":\"" + esc(titleBarColor) + "\","
                + "\"rotation\":\"" + esc(rotation) + "\","
                + "\"fullscreen\":" + fullscreen + ","
                + "\"hideTitleBar\":" + hideTitleBar + ","
                + "\"allowLongPress\":" + allowLongPress + ","
                + "\"showLoading\":" + showLoading + ","
                + "\"allowZoom\":" + allowZoom + ","
                + "\"pcMode\":" + pcMode + ","
                + "\"mediaAutoplay\":" + mediaAutoplay + ","
                + "\"swipeRefresh\":" + swipeRefresh + ","
                + "\"allowCamera\":" + allowCamera + ","
                + "\"allowMicrophone\":" + allowMicrophone
                + "}";
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}

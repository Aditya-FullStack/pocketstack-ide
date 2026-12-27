package com.nj.pocketweb.export;

import java.util.Locale;

/** Everything the user can set before an APK is built from a project. */
public final class ExportOptions {

    public String appName = "";
    public String type = "html";
    public int port = 47438;
    public String packageName = "";
    public int minSdk = 21;
    public int targetSdk = 34;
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
    public boolean allowStorage = false;
    public boolean allowLocation = false;
    public boolean allowNotifications = false;
    public boolean allowVibrate = false;
    public boolean showSplash = true;
    public String splashColor = "#1F6FEB";
    /** Absolute path of the icon image the user picked, or null for the default icon. */
    public String iconPath = null;

    /** Which runtimes are bundled into the exported APK. Only the project's own type is on. */
    public boolean runtimePhp = false;
    public boolean runtimeNode = false;
    public boolean runtimePython = false;

    public static ExportOptions forProject(String projectName, String entryFile) {
        return forProject(projectName, entryFile, "html", 47438);
    }

    public static ExportOptions forProject(String projectName, String entryFile, String type,
                                           int port) {
        ExportOptions o = new ExportOptions();
        o.appName = projectName;
        o.packageName = packageFor(projectName);
        o.homepage = entryFile == null ? "index.html" : entryFile;
        o.type = type == null ? "html" : type;
        o.port = port;
        o.runtimePhp = "php".equals(o.type);
        o.runtimeNode = "node".equals(o.type);
        o.runtimePython = "python".equals(o.type);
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
                + "\"appName\":\"" + esc(appName) + "\","
                + "\"type\":\"" + esc(type) + "\","
                + "\"port\":" + port + ","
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
                + "\"allowMicrophone\":" + allowMicrophone + ","
                + "\"allowStorage\":" + allowStorage + ","
                + "\"allowLocation\":" + allowLocation + ","
                + "\"allowNotifications\":" + allowNotifications + ","
                + "\"allowVibrate\":" + allowVibrate + ","
                + "\"showSplash\":" + showSplash + ","
                + "\"splashColor\":\"" + esc(splashColor) + "\","
                + "\"runtimePhp\":" + runtimePhp + ","
                + "\"runtimeNode\":" + runtimeNode + ","
                + "\"runtimePython\":" + runtimePython
                + "}";
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}

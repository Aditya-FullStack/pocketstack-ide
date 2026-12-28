package com.nj.pocketweb.settings;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

import com.nj.pocketweb.R;

/** App-wide preferences: theme mode and the two runtime ports. */
public final class Settings {

    // TCP ports stop at 65535, so 97438 is not usable; 47438 is the closest valid form.
    public static final int DEFAULT_SERVER_PORT = 47438;
    public static final int DEFAULT_PHP_PORT = 9000;

    public static final int THEME_SYSTEM = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;

    private static final String PREFS = "pocketstack_settings";
    private static final String KEY_THEME = "theme_mode";
    private static final String KEY_APACHE_PORT = "apache_port";
    private static final String KEY_PHP_PORT = "php_port";
    private static final String KEY_PHP_VERSION = "php_version";
    private static final String KEY_PHP_MEMORY = "php_memory_mb";

    private Settings() {
    }

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---- theme ------------------------------------------------------------

    public static int themeMode(Context ctx) {
        return prefs(ctx).getInt(KEY_THEME, THEME_SYSTEM);
    }

    public static void setThemeMode(Context ctx, int mode) {
        prefs(ctx).edit().putInt(KEY_THEME, mode).apply();
        applyTheme(mode);
    }

    public static void applyTheme(Context ctx) {
        applyTheme(themeMode(ctx));
    }

    public static void applyTheme(int mode) {
        switch (mode) {
            case THEME_LIGHT:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
                break;
            case THEME_DARK:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
                break;
            default:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
                break;
        }
    }

    public static boolean isDark(Context ctx) {
        int mode = themeMode(ctx);
        if (mode == THEME_DARK) {
            return true;
        }
        if (mode == THEME_LIGHT) {
            return false;
        }
        int nightMode = ctx.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return nightMode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    // ---- ports ------------------------------------------------------------

    public static int serverPort(Context ctx) {
        int port = prefs(ctx).getInt(KEY_APACHE_PORT, DEFAULT_SERVER_PORT);
        // Builds before 2026.12.10 shipped 8080, and 2026.12.10 shipped an invalid 97438.
        if ((port == 8080 || port > 65535) && !prefs(ctx).getBoolean("port_migrated", false)) {
            port = DEFAULT_SERVER_PORT;
            prefs(ctx).edit().putInt(KEY_APACHE_PORT, port)
                    .putBoolean("port_migrated", true).apply();
        }
        return isValidPort(port) ? port : DEFAULT_SERVER_PORT;
    }

    public static void setApachePort(Context ctx, int port) {
        prefs(ctx).edit().putInt(KEY_APACHE_PORT, port).apply();
    }

    public static int phpPort(Context ctx) {
        return prefs(ctx).getInt(KEY_PHP_PORT, DEFAULT_PHP_PORT);
    }

    public static void setPhpPort(Context ctx, int port) {
        prefs(ctx).edit().putInt(KEY_PHP_PORT, port).apply();
    }

    /** Android (like any Unix) refuses ports below 1024 without root. */
    // ---- php runtime ------------------------------------------------------

    /** Bundled runtime; other versions can be dropped into PocketWeb/config/php/<version>/. */
    public static final String DEFAULT_PHP_VERSION = "8.5";

    public static String phpVersion(Context ctx) {
        return prefs(ctx).getString(KEY_PHP_VERSION, DEFAULT_PHP_VERSION);
    }

    public static void setPhpVersion(Context ctx, String version) {
        prefs(ctx).edit().putString(KEY_PHP_VERSION, version).apply();
    }

    /** memory_limit handed to php-cgi, in MB. */
    public static int phpMemoryMb(Context ctx) {
        return prefs(ctx).getInt(KEY_PHP_MEMORY, 128);
    }

    public static void setPhpMemoryMb(Context ctx, int mb) {
        prefs(ctx).edit().putInt(KEY_PHP_MEMORY, mb).apply();
    }

    // ---- editor ------------------------------------------------------------

    public static final String EDITOR_DEFAULT = "default";
    public static final String EDITOR_PLAIN = "plain";

    public static String editorMode(Context ctx) {
        return prefs(ctx).getString("editor_mode", EDITOR_DEFAULT);
    }

    public static void setEditorMode(Context ctx, String mode) {
        prefs(ctx).edit().putString("editor_mode", mode).apply();
    }

    // ---- git ---------------------------------------------------------------

    public static String gitOwner(Context ctx) {
        return prefs(ctx).getString("git_owner", "");
    }

    public static String gitRepo(Context ctx) {
        return prefs(ctx).getString("git_repo", "");
    }

    public static String gitBranch(Context ctx) {
        return prefs(ctx).getString("git_branch", "main");
    }

    public static String gitToken(Context ctx) {
        return prefs(ctx).getString("git_token", "");
    }

    public static void setGit(Context ctx, String owner, String repo, String branch,
                              String token) {
        prefs(ctx).edit()
                .putString("git_owner", owner)
                .putString("git_repo", repo)
                .putString("git_branch", branch)
                .putString("git_token", token)
                .apply();
    }

    public static boolean isValidPort(int port) {
        return port >= 1024 && port <= 65535;
    }

    public static String portProblem(int port) {
        if (port < 1024) {
            return "Ports below 1024 are reserved - Android refuses them without root. Use 1024-65535.";
        }
        if (port > 65535) {
            return "Ports stop at 65535.";
        }
        return null;
    }

    /** True when nothing is listening on that port right now. */
    public static boolean isPortFree(int port) {
        try (java.net.ServerSocket socket = new java.net.ServerSocket()) {
            socket.setReuseAddress(true);
            socket.bind(new java.net.InetSocketAddress("0.0.0.0", port), 1);
            return true;
        } catch (Exception e) {
            return false;
        }
    }






    // ---- event sounds ------------------------------------------------------

    public static boolean soundsEnabled(Context ctx) {
        return prefs(ctx).getBoolean("event_sounds", true);
    }

    public static void setSoundsEnabled(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("event_sounds", on).apply();
        com.nj.pocketweb.Sounds.setEnabled(on);
    }

    // ---- accent colour -----------------------------------------------------

    private static final String KEY_ACCENT = "accent_choice";

    /** Names shown in Settings, in the same order as the overlay styles below. */
    public static final String[] ACCENT_NAMES = {"Blue", "Green", "Purple", "Orange", "Teal", "Red"};

    private static final int[] ACCENT_THEMES = {
            R.style.Theme_PocketWeb, R.style.Theme_PocketWeb_Green, R.style.Theme_PocketWeb_Purple,
            R.style.Theme_PocketWeb_Orange, R.style.Theme_PocketWeb_Teal,
            R.style.Theme_PocketWeb_Red};

    public static int accentChoice(Context ctx) {
        int choice = prefs(ctx).getInt(KEY_ACCENT, 0);
        return choice < 0 || choice >= ACCENT_THEMES.length ? 0 : choice;
    }

    public static void setAccentChoice(Context ctx, int choice) {
        prefs(ctx).edit().putInt(KEY_ACCENT, Math.max(0, Math.min(choice, ACCENT_THEMES.length - 1)))
                .apply();
    }

    /**
     * Applies the chosen accent theme. Must be called before super.onCreate() - a theme set any
     * later is ignored by AppCompat, which is why the old applyStyle() call did nothing.
     */
    public static void applyAccent(android.app.Activity activity) {
        activity.setTheme(ACCENT_THEMES[accentChoice(activity)]);
    }

    /** The resolved accent colour of the current theme. */
    public static int accentColor(Context ctx) {
        android.util.TypedValue value = new android.util.TypedValue();
        if (ctx.getTheme().resolveAttribute(androidx.appcompat.R.attr.colorPrimary, value, true)
                && value.resourceId != 0) {
            return androidx.core.content.ContextCompat.getColor(ctx, value.resourceId);
        }
        return androidx.core.content.ContextCompat.getColor(ctx, R.color.accent);
    }

    // ---- debug menu toggles -----------------------------------------------

    /** Local-only premium override (debug menu). Never touches the server lists. */
    public static boolean debugPremium(Context ctx) {
        return prefs(ctx).getBoolean("debug_premium", false);
    }

    public static void setDebugPremium(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("debug_premium", on).apply();
    }


    public static boolean liveReload(Context ctx) {
        return prefs(ctx).getBoolean("debug_live_reload", true);
    }

    public static void setLiveReload(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("debug_live_reload", on).apply();
    }

    public static boolean directoryListing(Context ctx) {
        return prefs(ctx).getBoolean("debug_dir_listing", true);
    }

    public static void setDirectoryListing(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("debug_dir_listing", on).apply();
    }

    public static boolean phpDisplayErrors(Context ctx) {
        return prefs(ctx).getBoolean("debug_php_errors", false);
    }

    public static void setPhpDisplayErrors(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("debug_php_errors", on).apply();
    }

    public static void resetPorts(Context ctx) {
        prefs(ctx).edit()
                .putInt(KEY_APACHE_PORT, DEFAULT_SERVER_PORT)
                .putInt(KEY_PHP_PORT, DEFAULT_PHP_PORT)
                .apply();
    }
}

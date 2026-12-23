package com.nj.pocketweb.runtime;

import android.content.Context;

import com.nj.pocketweb.project.ProjectStore;

import java.io.File;
import java.io.IOException;

/**
 * Writes the PHP configuration used by the bundled {@code php-cgi} worker.
 *
 * <p>The app serves sites with its own Java server, so there is no Apache config and no
 * {@code php-fpm}: PHP runs as {@code php-cgi -b 127.0.0.1:<port>}. Only {@code php.ini} is needed.
 */
public final class HttpdConfigWriter {

    private HttpdConfigWriter() {
    }

    /** php.ini lives in PocketWeb/config; errors go to PocketWeb/logs instead of the page. */
    public static File writePhpIni(Context ctx) throws IOException {
        File phpDir = ProjectStore.configRoot(ctx);
        File ini = new File(phpDir, "php.ini");
        String version = "; pocketweb-ini: 4\n";
        if (ini.isFile()) {
            String existing = ProjectStore.readText(ini);
            if (existing.startsWith(version)) {
                return ini;
            }
        }
        String body = version
                + "memory_limit = 128M\n"
                + "upload_max_filesize = 32M\n"
                + "post_max_size = 32M\n"
                + "display_errors = Off\n"
                + "display_startup_errors = Off\n"
                + "log_errors = On\n"
                + "error_log = \"" + new File(ProjectStore.logsRoot(ctx), "php-error.log")
                .getAbsolutePath() + "\"\n"
                + "error_reporting = E_ALL\n"
                + "html_errors = Off\n"
                + "date.timezone = UTC\n"
                + "sys_temp_dir = \"" + AssetInstaller.tmpDir(ctx).getAbsolutePath() + "\"\n"
                + "opcache.enable = 0\n";
        ProjectStore.writeText(ini, body);
        return ini;
    }
}

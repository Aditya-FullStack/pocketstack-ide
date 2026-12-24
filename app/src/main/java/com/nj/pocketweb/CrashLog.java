package com.nj.pocketweb;

import android.content.Context;
import android.util.Log;

import com.nj.pocketweb.project.ProjectStore;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Last-resort handler: an uncaught exception is written to PocketWeb/logs/crash.log before the
 * default handler runs, so a user can send us the file instead of guessing.
 */
public final class CrashLog {

    private static final String TAG = "CrashLog";

    private CrashLog() {
    }

    public static void install(final Context ctx) {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                File dir = ProjectStore.logsRoot(ctx);
                File file = new File(dir, "crash.log");
                StringWriter text = new StringWriter();
                PrintWriter out = new PrintWriter(text);
                out.println("---- " + new java.util.Date() + " ----");
                out.println("thread: " + thread.getName());
                error.printStackTrace(out);
                out.flush();
                ProjectStore.writeText(file, text.toString());
            } catch (Exception e) {
                Log.w(TAG, "could not write crash log", e);
            }
            if (previous != null) {
                previous.uncaughtException(thread, error);
            }
        });
    }
}

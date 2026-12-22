package com.pocketstack.ide.preview;

import android.content.Context;
import android.util.Log;
import android.webkit.WebView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Bundles eruda (the in-page devtools console) inside the APK and injects it into the preview
 * WebView on demand. Bundling beats a CDN reference: it works offline and cannot be blocked.
 */
public final class ErudaInjector {

    private static final String TAG = "ErudaInjector";
    private static final String ASSET = "eruda.min.js";

    private static String source;
    private static boolean injected;

    private ErudaInjector() {
    }

    public static boolean isInjected() {
        return injected;
    }

    /** First call injects eruda and opens it, later calls just toggle the panel. */
    public static void toggle(Context ctx, WebView webView) {
        if (webView == null) {
            return;
        }
        if (source == null) {
            source = read(ctx);
        }
        if (source == null) {
            Log.w(TAG, "eruda.min.js is missing from assets");
            return;
        }
        if (!injected) {
            webView.evaluateJavascript(source, null);
            webView.evaluateJavascript("eruda.init({ defaults: { displaySize: 50 } });", null);
            injected = true;
        } else {
            webView.evaluateJavascript("eruda.get('console') && eruda.show();", null);
        }
    }

    public static void showConsole(WebView webView) {
        if (webView != null && injected) {
            webView.evaluateJavascript("eruda.show('console');", null);
        }
    }

    private static String read(Context ctx) {
        try (InputStream in = ctx.getAssets().open(ASSET)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            Log.w(TAG, "Cannot read " + ASSET, e);
            return null;
        }
    }
}

package com.pocketstack.ide.preview;

import android.content.Context;
import android.util.Log;
import android.webkit.WebView;

/**
 * Adds eruda (the in-page devtools console) to the preview page.
 *
 * <p>The 444 KB script is served by the local server at {@code /_pocketstack/eruda.js} and the page
 * gets one small script tag, instead of pushing the whole source through
 * {@code evaluateJavascript}. That is why the old build failed with
 * {@code ReferenceError: eruda is not defined}: the injection was lost on every reload while the
 * "already injected" flag stayed set.
 */
public final class ErudaInjector {

    private static final String TAG = "ErudaInjector";
    private static final String LOADER =
            "(function(){"
                    + "if(window.eruda&&window.eruda.init){try{window.eruda.init();"
                    + "window.eruda.show();}catch(e){}return;}"
                    + "var s=document.createElement('script');"
                    + "s.src='/_pocketstack/eruda.js';"
                    + "s.onload=function(){try{window.eruda.init();window.eruda.show();}"
                    + "catch(e){console.warn('eruda failed',e);}};"
                    + "s.onerror=function(){console.warn('eruda script could not load');};"
                    + "document.head.appendChild(s);"
                    + "})();";

    private static boolean injected;

    private ErudaInjector() {
    }

    /** Called whenever a page starts loading: the injected tag does not survive a reload. */
    public static void reset() {
        injected = false;
    }

    public static boolean isInjected() {
        return injected;
    }

    public static void toggle(Context ctx, WebView webView) {
        if (webView == null) {
            return;
        }
        webView.evaluateJavascript(LOADER, value -> Log.i(TAG, "eruda loader: " + value));
        injected = true;
    }

    public static void showConsole(WebView webView) {
        if (webView != null) {
            webView.evaluateJavascript(
                    "(function(){if(window.eruda){window.eruda.show('console');}})();", null);
        }
    }
}

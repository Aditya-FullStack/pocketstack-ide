package com.nj.pocketweb.export.app;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * Shows the website that was bundled into assets/www by the PocketWeb exporter.
 * The export options live in assets/pocketweb.json and are applied here on start.
 */
public class MainActivity extends Activity {

    private WebView webView;
    private JSONObject config = new JSONObject();
    private ShellRuntime runtime;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        config = readConfig();

        if (opt("fullscreen", false)) {
            getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                    WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }
        String rotation = config.optString("rotation", "auto");
        if ("portrait".equals(rotation)) {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        } else if ("landscape".equals(rotation)) {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        }

        FrameLayout root = new FrameLayout(this);
        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(opt("allowZoom", true));
        settings.setBuiltInZoomControls(opt("allowZoom", true));
        settings.setDisplayZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(!opt("mediaAutoplay", false));
        if (opt("pcMode", false)) {
            settings.setUserAgentString(settings.getUserAgentString() + " PC");
            settings.setUseWideViewPort(true);
            settings.setLoadWithOverviewMode(true);
        }
        webView.setLongClickable(opt("allowLongPress", true));
        webView.setOnLongClickListener(v -> !opt("allowLongPress", true));
        webView.setWebViewClient(new WebViewClient());
        root.addView(webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        if (!opt("hideTitleBar", false)) {
            TextView title = new TextView(this);
            title.setText(getApplicationInfo().loadLabel(getPackageManager()));
            title.setTextColor(Color.WHITE);
            title.setTextSize(18f);
            title.setPadding(28, 24, 28, 24);
            try {
                title.setBackgroundColor(Color.parseColor(
                        config.optString("titleBarColor", "#3F51B5")));
            } catch (Exception e) {
                title.setBackgroundColor(Color.parseColor("#3F51B5"));
            }
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            root.addView(title, lp);
            webView.setPadding(0, 96, 0, 0);
        }

        // Splash: a coloured panel with the app name that disappears once the page is ready.
        final View splash;
        if (opt("showSplash", true)) {
            FrameLayout splashView = new FrameLayout(this);
            splashView.setBackgroundColor(splashColor());
            TextView splashName = new TextView(this);
            splashName.setText(getApplicationInfo().loadLabel(getPackageManager()));
            splashName.setTextColor(Color.WHITE);
            splashName.setTextSize(22f);
            FrameLayout.LayoutParams nameLp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT);
            nameLp.gravity = android.view.Gravity.CENTER;
            splashView.addView(splashName, nameLp);
            root.addView(splashView, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
            splash = splashView;
        } else {
            splash = null;
        }

        final ProgressBar spinner;
        if (opt("showLoading", true)) {
            spinner = new ProgressBar(this);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(96, 96);
            lp.gravity = android.view.Gravity.CENTER;
            root.addView(spinner, lp);
        } else {
            spinner = null;
        }
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                if (spinner != null) {
                    spinner.setVisibility(View.GONE);
                }
                hideSplash(splash);
            }
        });

        setContentView(root);

        String type = config.optString("type", "html");
        String home = config.optString("homepage", "index.html");
        if (home.startsWith("/")) {
            home = home.substring(1);
        }
        if ("html".equals(type)) {
            webView.loadUrl("file:///android_asset/www/" + home);
        } else {
            startShellRuntime(type, home);
        }
    }

    private int splashColor() {
        try {
            return Color.parseColor(config.optString("splashColor", "#1F6FEB"));
        } catch (Exception e) {
            return Color.parseColor("#1F6FEB");
        }
    }

    private void hideSplash(View splash) {
        if (splash != null && splash.getParent() != null) {
            ((android.view.ViewGroup) splash.getParent()).removeView(splash);
        }
    }

    /** PHP, Node and Python projects: run the runtime, then load the local server. */
    private void startShellRuntime(String type, String entry) {
        ShellProject project = new ShellProject();
        project.name = config.optString("appName", "PocketWeb app");
        project.type = type;
        project.entryFile = entry;
        project.port = config.optInt("port", 3000);
        runtime = new ShellRuntime(this, project);
        Thread starter = new Thread(() -> {
            try {
                runtime.start();
                runOnUiThread(() -> webView.loadUrl(
                        "http://127.0.0.1:" + runtime.frontPort() + "/"));
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                runOnUiThread(() -> showRuntimeError(msg));
            }
        }, "shell-runtime");
        starter.start();
    }

    private void showRuntimeError(String message) {
        TextView error = new TextView(this);
        error.setText("The app could not start its server.\n\n" + message);
        error.setPadding(48, 48, 48, 48);
        error.setTextSize(14f);
        FrameLayout parent = (FrameLayout) webView.getParent();
        parent.addView(error);
    }

    private boolean opt(String key, boolean fallback) {
        return config.optBoolean(key, fallback);
    }

    private JSONObject readConfig() {
        try (InputStream in = getAssets().open("pocketweb.json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new JSONObject(out.toString("UTF-8"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && webView != null && webView.canGoBack()) {
            webView.goBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        if (runtime != null) {
            runtime.stop();
        }
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}

package com.nj.pocketweb.preview;

import com.nj.pocketweb.R;
import com.nj.pocketweb.project.Project;
import com.nj.pocketweb.project.ProjectStore;
import com.nj.pocketweb.runtime.RuntimeManager;
import com.nj.pocketweb.runtime.RuntimeService;
import com.nj.pocketweb.settings.Settings;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import android.view.Menu;
import android.view.MenuItem;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import java.io.File;

/** Full-screen WebView preview plus a collapsible runtime console. */
public class PreviewActivity extends AppCompatActivity implements RuntimeManager.LogSink {

    public static final String EXTRA_PROJECT = "project_dir";
    public static final String EXTRA_OPEN_CONSOLE = "open_console";

    private WebView webView;
    private TextView console;
    private ScrollView consoleScroll;
    private View consolePanel;
    private Project project;
    private boolean desktopMode;
    private static final String PREF_DESKTOP = "preview_desktop_mode";
    private long lastReloadVersion = -1;
    private final android.os.Handler liveHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());

    public static final String EXTRA_PATH = "preview_path";

    /** Opens the project root. */
        public static Intent intent(android.content.Context ctx, File projectDir, boolean openConsole) {
        return new Intent(ctx, PreviewActivity.class)
                .putExtra(EXTRA_PROJECT, projectDir.getAbsolutePath())
                .putExtra(EXTRA_OPEN_CONSOLE, openConsole);
    }

    /** Opens one file inside the project, e.g. /index.html or /about.php. */
    public static Intent fileIntent(android.content.Context ctx, File projectDir, String relativePath,
                                    boolean openConsole) {
        return intent(ctx, projectDir, openConsole).putExtra(EXTRA_PATH, relativePath);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.nj.pocketweb.settings.Settings.applyAccent(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_preview);

        String dir = getIntent().getStringExtra(EXTRA_PROJECT);
        if (dir == null) {
            finish();
            return;
        }
        project = ProjectStore.load(new File(dir));
        desktopMode = getSharedPreferences("preview", MODE_PRIVATE)
                .getBoolean(PREF_DESKTOP, false);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(false);
        }
        toolbar.setNavigationOnClickListener(v -> finish());

        webView = findViewById(R.id.webview);
        startLiveReload();
        console = findViewById(R.id.console);
        consoleScroll = findViewById(R.id.console_scroll);
        consolePanel = findViewById(R.id.console_panel);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setCacheMode(android.webkit.WebSettings.LOAD_DEFAULT);
        s.setLoadsImagesAutomatically(true);
        s.setBlockNetworkImage(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        applyViewport();

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                // The injected eruda tag does not survive a reload.
                ErudaInjector.reset();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                applyDesktopViewport();
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                append("web  " + m.message() + "  (" + m.sourceId() + ":" + m.lineNumber() + ")");
                return true;
            }
        });

        RuntimeManager.get(this).addSink(this);
        console.setText(RuntimeManager.get(this).snapshot());

        findViewById(R.id.btn_clear).setOnClickListener(v -> {
            RuntimeManager.get(this).clearLog();
            console.setText("");
        });

        if (getIntent().getBooleanExtra(EXTRA_OPEN_CONSOLE, false)) {
            consolePanel.setVisibility(View.VISIBLE);
        }

        if (!RuntimeManager.get(this).isRunning()) {
            startRuntime();
        } else {
            loadPreview();
        }
    }

    private void startRuntime() {
        append("starting " + project.type + " runtime...");
        new Thread(() -> {
            try {
                RuntimeManager.get(this).start(project);
                RuntimeService.start(this);
                runOnUiThread(() -> {
                    if (!alive()) {
                        return;
                    }
                    com.nj.pocketweb.Sounds.play(this, com.nj.pocketweb.Sounds.START);
                    loadPreview();
                });
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    consolePanel.setVisibility(View.VISIBLE);
                    append("ERROR  " + msg);
                    com.nj.pocketweb.Sounds.play(this, com.nj.pocketweb.Sounds.ERROR);
                    Toast.makeText(this, "Runtime failed - see console", Toast.LENGTH_LONG).show();
                });
            }
        }, "preview-start").start();
    }

    /** True while the screen still exists - async work must not touch views after onDestroy. */
    private boolean alive() {
        return !isFinishing() && !isDestroyed() && webView != null;
    }

    private void loadPreview() {
        if (!alive()) {
            return;
        }
        final int port = Settings.serverPort(this);
        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null || path.isEmpty()) {
            path = "/";
        } else if (!path.startsWith("/")) {
            path = "/" + path;
        }
        final String url = "http://127.0.0.1:" + port + path;
        append("loading " + url);
        // Load immediately; if the server was still coming up, retry once shortly after.
        webView.loadUrl(url);
        webView.postDelayed(() -> {
            if (isFinishing() || isDestroyed() || webView == null) {
                return;
            }
            if (webView.getUrl() == null || webView.getProgress() < 100) {
                webView.loadUrl(url);
            }
        }, 900);
    }

    private void reload() {
        if (!alive()) {
            return;
        }
        if (!RuntimeManager.get(this).isRunning()) {
            append("server is not running - restarting");
            startRuntime();
            return;
        }
        String current = webView.getUrl();
        if (current == null) {
            loadPreview();
        } else {
            webView.reload();
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.preview_menu, menu);
        MenuItem desktop = menu.findItem(R.id.action_desktop);
        if (desktop != null) {
            desktop.setChecked(desktopMode);
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_desktop) {
            desktopMode = !desktopMode;
            getSharedPreferences("preview", MODE_PRIVATE).edit()
                    .putBoolean(PREF_DESKTOP, desktopMode).apply();
            item.setChecked(desktopMode);
            applyViewport();
            webView.reload();
            Toast.makeText(this, desktopMode ? "Desktop mode" : "Mobile mode", Toast.LENGTH_SHORT).show();
            return true;
        }
        if (id == R.id.action_reload) {
            reload();
            return true;
        }
        if (id == R.id.action_eruda) {
            String url = webView.getUrl();
            if (url == null || !url.startsWith("http")) {
                append("eruda needs a loaded page - reload first");
            } else {
                ErudaInjector.toggle(this, webView);
            }
            return true;
        }
        if (id == R.id.action_browser) {
            String url = webView.getUrl();
            if (url == null || !url.startsWith("http")) {
                append("nothing loaded yet");
            } else {
                try {
                    startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(url)));
                } catch (Exception e) {
                    append("no browser app: " + e.getMessage());
                }
            }
            return true;
        }
        if (id == R.id.action_console) {
            toggleConsole();
            return true;
        }
        if (id == R.id.action_exit) {
            exitToMain();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /** Stops the server and goes back to the project list, clearing the screens behind it. */
    private void exitToMain() {
        RuntimeManager.get(this).stop();
        RuntimeService.stop(this);
        android.content.Intent home = new android.content.Intent(this,
                com.nj.pocketweb.MainActivity.class);
        home.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(home);
        finish();
    }

    /**
     * Mobile is the default; desktop mode sends a desktop user agent and lets the page lay out
     * at a desktop width (wide viewport), zoomed out to fit the screen.
     */
    private void applyViewport() {
        WebSettings settings = webView.getSettings();
        if (desktopMode) {
            settings.setUserAgentString("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/124.0 Safari/537.36");
            settings.setUseWideViewPort(true);
            settings.setLoadWithOverviewMode(true);
            settings.setSupportZoom(true);
            settings.setBuiltInZoomControls(true);
            settings.setDisplayZoomControls(false);
            webView.setInitialScale(0);
        } else {
            settings.setUserAgentString(null);
            settings.setUseWideViewPort(true);
            settings.setLoadWithOverviewMode(true);
            webView.setInitialScale(0);
        }
    }

    /** Desktop mode: pages that ask for width=device-width are widened to a desktop viewport. */
    private void applyDesktopViewport() {
        if (webView == null || !desktopMode) {
            return;
        }
        webView.evaluateJavascript(
                "(function(){var m=document.querySelector('meta[name=viewport]');"
                        + "if(!m){m=document.createElement('meta');m.name='viewport';"
                        + "document.head.appendChild(m);}"
                        + "m.setAttribute('content','width=1280');})();", null);
    }

    /** Reloads the page when the editor saved a file (live reload). */
    private void startLiveReload() {
        liveHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                long version = com.nj.pocketweb.net.LiveReload.version();
                if (lastReloadVersion < 0) {
                    lastReloadVersion = version;
                } else if (version != lastReloadVersion) {
                    lastReloadVersion = version;
                    if (!isFinishing() && !isDestroyed() && webView != null
                            && com.nj.pocketweb.settings.Settings.liveReload(PreviewActivity.this)
                            && RuntimeManager.get(PreviewActivity.this).isRunning()) {
                        webView.reload();
                        append("live reload");
                    }
                }
                liveHandler.postDelayed(this, 1500);
            }
        }, 1500);
    }

    private void toggleConsole() {
        consolePanel.setVisibility(consolePanel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
    }

    private void append(final String line) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            console.append(line + "\n");
            consoleScroll.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    consoleScroll.fullScroll(View.FOCUS_DOWN);
                }
            });
        });
    }

    @Override
    public void onLog(String line) {
        append(line);
    }

    @Override
    protected void onDestroy() {
        RuntimeManager.get(this).removeSink(this);
        liveHandler.removeCallbacksAndMessages(null);
        if (webView != null) {
            webView.stopLoading();
            webView.setWebChromeClient(null);
            webView.setWebViewClient(new WebViewClient());
            if (webView.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) webView.getParent()).removeView(webView);
            }
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (consolePanel.getVisibility() == View.VISIBLE) {
            consolePanel.setVisibility(View.GONE);
            return;
        }
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        super.onBackPressed();
    }
}

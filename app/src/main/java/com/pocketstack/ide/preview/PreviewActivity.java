package com.pocketstack.ide.preview;

import com.pocketstack.ide.R;
import com.pocketstack.ide.project.Project;
import com.pocketstack.ide.project.ProjectStore;
import com.pocketstack.ide.runtime.RuntimeManager;
import com.pocketstack.ide.runtime.RuntimeService;
import com.pocketstack.ide.settings.Settings;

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

import androidx.appcompat.app.AppCompatActivity;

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

    public static Intent intent(android.content.Context ctx, File projectDir, boolean openConsole) {
        return new Intent(ctx, PreviewActivity.class)
                .putExtra(EXTRA_PROJECT, projectDir.getAbsolutePath())
                .putExtra(EXTRA_OPEN_CONSOLE, openConsole);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_preview);

        String dir = getIntent().getStringExtra(EXTRA_PROJECT);
        if (dir == null) {
            finish();
            return;
        }
        project = ProjectStore.load(new File(dir));

        webView = findViewById(R.id.webview);
        console = findViewById(R.id.console);
        consoleScroll = findViewById(R.id.console_scroll);
        consolePanel = findViewById(R.id.console_panel);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);

        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                append("web  " + m.message() + "  (" + m.sourceId() + ":" + m.lineNumber() + ")");
                return true;
            }
        });

        RuntimeManager.get(this).addSink(this);
        console.setText(RuntimeManager.get(this).snapshot());

        android.widget.TextView urlLabel = findViewById(R.id.url_label);
        if (urlLabel != null) {
            urlLabel.setText("0.0.0.0:" + Settings.apachePort(this));
        }

        findViewById(R.id.btn_eruda).setOnClickListener(v -> {
            String url = webView.getUrl();
            if (url == null || !url.startsWith("http")) {
                append("eruda needs a loaded page - press RELOAD first");
                return;
            }
            ErudaInjector.toggle(this, webView);
            append("eruda console " + (ErudaInjector.isInjected() ? "on" : "off"));
        });

        findViewById(R.id.btn_reload).setOnClickListener(v -> reload());
        findViewById(R.id.btn_stop).setOnClickListener(v -> {
            RuntimeManager.get(this).stop();
            RuntimeService.stop(this);
            append("server stopped");
        });
        findViewById(R.id.btn_console).setOnClickListener(v -> toggleConsole());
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
                runOnUiThread(this::loadPreview);
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                runOnUiThread(() -> {
                    consolePanel.setVisibility(View.VISIBLE);
                    append("ERROR  " + msg);
                    Toast.makeText(this, "Runtime failed - see console", Toast.LENGTH_LONG).show();
                });
            }
        }, "preview-start").start();
    }

    private void loadPreview() {
        final int port = Settings.apachePort(this);
        final String url = "http://127.0.0.1:" + port + "/";
        append("loading " + url);
        new Thread(() -> {
            boolean up = RuntimeManager.waitForPort(port, 10000);
            runOnUiThread(() -> {
                if (up) {
                    webView.loadUrl(url);
                } else {
                    append("port " + port + " never opened");
                }
            });
        }, "preview-poll").start();
    }

    private void reload() {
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

    private void toggleConsole() {
        consolePanel.setVisibility(consolePanel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
    }

    private void append(final String line) {
        runOnUiThread(() -> {
            console.append(line + "\n");
            consoleScroll.post(() -> consoleScroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    @Override
    public void onLog(String line) {
        append(line);
    }

    @Override
    protected void onDestroy() {
        RuntimeManager.get(this).removeSink(this);
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (consolePanel.getVisibility() == View.VISIBLE) {
            consolePanel.setVisibility(View.GONE);
            return;
        }
        super.onBackPressed();
    }
}

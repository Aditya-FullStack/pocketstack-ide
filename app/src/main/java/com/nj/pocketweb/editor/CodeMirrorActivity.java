package com.nj.pocketweb.editor;

import android.annotation.SuppressLint;
import android.content.Context;
import androidx.appcompat.app.AppCompatActivity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Alternative editor: CodeMirror inside a WebView, chosen in Settings.
 *
 * <p>The page and the library ship in {@code assets/codemirror}, so it works offline; the file is
 * handed to the page through JavaScript and read back the same way when saving.
 */
public class CodeMirrorActivity extends AppCompatActivity {

    private static final String TAG = "CodeMirrorActivity";
    private static final String EXTRA_FILE = "file";

    private WebView webView;
    private File file;
    private boolean dirty;

    public static Intent intent(Context ctx, File file) {
        return new Intent(ctx, CodeMirrorActivity.class).putExtra(EXTRA_FILE, file.getAbsolutePath());
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String path = getIntent().getStringExtra(EXTRA_FILE);
        if (path == null) {
            finish();
            return;
        }
        file = new File(path);

        webView = new WebView(this);
        setContentView(webView);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setAllowFileAccess(true);
        webView.getSettings().setAllowFileAccessFromFileURLs(true);
        webView.getSettings().setAllowUniversalAccessFromFileURLs(true);
        webView.addJavascriptInterface(new Bridge(), "Android");
        webView.loadDataWithBaseURL("file:///android_asset/codemirror/", page(), "text/html",
                "utf-8", null);
        webView.setWebViewClient(new android.webkit.WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                loadContent();
            }
        });
        setTitle(file.getName());
    }

    private String page() {
        try (InputStream in = getAssets().open("codemirror/editor.html")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            Log.w(TAG, "editor page missing", e);
            return "<html><body style='font-family:sans-serif'>Editor assets are missing.</body></html>";
        }
    }

    private void loadContent() {
        if (file.length() > 2 * 1024 * 1024) {
            Toast.makeText(this, "This file is too large for CodeMirror, using the default editor",
                    Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        String text;
        try {
            text = com.nj.pocketweb.project.ProjectStore.readText(file);
        } catch (IOException e) {
            Toast.makeText(this, "Cannot read " + file.getName(), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        String mode = modeFor(file.getName());
        String script = "window.loadFile(" + quote(text) + "," + quote(mode) + ");";
        webView.evaluateJavascript(script, null);
    }

    private void save() {
        webView.evaluateJavascript("window.getText ? window.getText() : '';", value -> {
            String text = unquote(value);
            try {
                com.nj.pocketweb.project.ProjectStore.writeText(file, text);
                dirty = false;
                com.nj.pocketweb.net.LiveReload.bump();
            } catch (IOException e) {
                Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            save();
        } catch (Exception ignored) {
            // Never let a save failure crash the editor.
        }
    }

    @Override
    public void onBackPressed() {
        save();
        super.onBackPressed();
    }

    private static String modeFor(String name) {
        String lower = name.toLowerCase(java.util.Locale.US);
        if (lower.endsWith(".php")) {
            return "application/x-httpd-php";
        }
        if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            return "htmlmixed";
        }
        if (lower.endsWith(".js") || lower.endsWith(".mjs")) {
            return "javascript";
        }
        if (lower.endsWith(".css")) {
            return "css";
        }
        if (lower.endsWith(".py")) {
            return "python";
        }
        if (lower.endsWith(".xml") || lower.endsWith(".svg")) {
            return "xml";
        }
        return "htmlmixed";
    }

    /** JSON-ish quoting that CodeMirror can consume as a JS string. */
    private static String quote(String text) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.append('"').toString();
    }

    /** evaluateJavascript hands back a JSON string literal. */
    private static String unquote(String json) {
        if (json == null || json.length() < 2) {
            return "";
        }
        if (!json.startsWith("\"")) {
            return json;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < json.length() - 1; i++) {
            char c = json.charAt(i);
            if (c == '\\' && i + 1 < json.length() - 1) {
                char next = json.charAt(++i);
                switch (next) {
                    case 'n':
                        sb.append('\n');
                        break;
                    case 'r':
                        sb.append('\r');
                        break;
                    case 't':
                        sb.append('\t');
                        break;
                    case 'u':
                        if (i + 4 < json.length()) {
                            sb.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16));
                            i += 4;
                        }
                        break;
                    default:
                        sb.append(next);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private class Bridge {
        @JavascriptInterface
        public void onDirty(boolean value) {
            dirty = value;
        }
    }
}

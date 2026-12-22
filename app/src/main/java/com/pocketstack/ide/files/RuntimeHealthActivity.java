package com.pocketstack.ide.files;

import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.pocketstack.ide.R;

import java.io.File;

/**
 * Shows which native runtimes are actually present and links to where each one comes from.
 * This is the "where do I get the libraries" screen.
 */
public class RuntimeHealthActivity extends AppCompatActivity {

    private static final String[][] BINARIES = {
            {"libhttpd.so", "Apache httpd 2.4 - the web server"},
            {"libapr-1.so", "Apache Portable Runtime"},
            {"libaprutil-1.so", "APR utility library"},
            {"libpcre2-8.so", "PCRE2 - regex engine used by httpd and mod_rewrite"},
            {"libexpat.so", "Expat - XML parser"},
            {"libphp-fpm.so", "php-fpm 8.x - runs .php files"},
            {"libnode.so", "Node.js - runs server.js"},
            {"libpython.so", "CPython - runs app.py"},
            {"libmod_mpm_prefork.so", "Apache prefork MPM module"},
            {"libmod_dir.so", "mod_dir module"},
            {"libmod_mime.so", "mod_mime module"},
            {"libmod_authz_core.so", "mod_authz_core module"},
            {"libmod_rewrite.so", "mod_rewrite module"},
            {"libmod_proxy.so", "mod_proxy module"},
            {"libmod_proxy_http.so", "mod_proxy_http module (Node/Python)"},
            {"libmod_proxy_fcgi.so", "mod_proxy_fcgi module (PHP)"},
    };

    private static final String[][] ASSETS = {
            {"template.apk", "The WebView APK the exporter re-signs"},
            {"python_stdlib.zip", "Zipped Python standard library"},
            {"eruda.min.js", "Bundled devtools console"},
            {"favicon.ico", "Default favicon copied into new projects"},
            {"nj.keystore", "NJ signing key used for exported APKs"},
    };

    private static final String[][] SOURCES = {
            {"Termux packages (prebuilt ARM64 Apache, PHP, Node, Python)",
                    "https://github.com/termux/termux-packages"},
            {"Apache httpd source", "https://httpd.apache.org/download.cgi"},
            {"Node.js for Android (nodejs-mobile)", "https://github.com/nodejs-mobile/nodejs-mobile"},
            {"CPython cross-compile for Android",
                    "https://github.com/python/cpython/blob/main/Android/README.rst"},
            {"Python standalone builds", "https://github.com/astral-sh/python-build-standalone"},
            {"eruda (already bundled)", "https://github.com/liriliri/eruda"},
            {"Full instructions: docs/SETUP_BINARIES.md",
                    "https://github.com/Aditya-FullStack/pocketstack-ide/blob/main/docs/SETUP_BINARIES.md"},
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_health);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        toolbar.setNavigationOnClickListener(v -> finish());

        LinearLayout content = findViewById(R.id.health_content);

        File libDir = new File(getApplicationInfo().nativeLibraryDir);
        int missing = 0;
        for (String[] binary : BINARIES) {
            boolean present = new File(libDir, binary[0]).isFile();
            if (!present) {
                missing++;
            }
            content.addView(row(binary[0], binary[1], present ? "\u2713 present" : "\u2717 missing",
                    present));
        }

        addSection(content, "Bundled assets");
        for (String[] asset : ASSETS) {
            boolean present = assetPresent(asset[0]);
            content.addView(row(asset[0], asset[1], present ? "\u2713 present" : "\u2717 missing",
                    present));
        }

        addSection(content, missing == 0
                ? "All runtimes present"
                : missing + " runtime librar" + (missing == 1 ? "y" : "ies") + " missing");
        content.addView(note("The app installs and runs without them, but Run/Preview only works "
                + "for a project type whose binary is present.\n\nFastest path: run "
                + "scripts/fetch-libs.sh in the repo (it pulls the Termux packages and renames them "
                + "into app/src/main/jniLibs/<abi>/ as lib*.so), then rebuild."));

        addSection(content, "Where to get them");
        for (String[] source : SOURCES) {
            content.addView(link(source[0], source[1]));
        }
    }

    private boolean assetPresent(String name) {
        try {
            getAssets().open(name).close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void addSection(LinearLayout parent, String title) {
        TextView header = new TextView(this);
        header.setText(title.toUpperCase());
        header.setTextSize(11f);
        header.setLetterSpacing(0.08f);
        header.setTextColor(getColor(R.color.text_secondary));
        header.setPadding(dp(18), dp(18), dp(18), dp(6));
        parent.addView(header);
    }

    private View row(String name, String purpose, String status, boolean ok) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.bg_card);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(12), dp(4), dp(12), dp(4));
        row.setLayoutParams(params);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));

        TextView title = new TextView(this);
        title.setText(name);
        title.setTextSize(14f);
        title.setTypeface(Typeface.MONOSPACE);
        title.setTextColor(getColor(R.color.text_primary));
        row.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText(purpose);
        subtitle.setTextSize(12f);
        subtitle.setTextColor(getColor(R.color.text_secondary));
        row.addView(subtitle);

        TextView badge = new TextView(this);
        badge.setText(status);
        badge.setTextSize(11f);
        badge.setTextColor(ok ? getColor(R.color.success) : getColor(R.color.danger));
        row.addView(badge);

        return row;
    }

    private View note(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(12f);
        view.setTextColor(getColor(R.color.text_secondary));
        view.setPadding(dp(18), dp(4), dp(18), dp(8));
        return view;
    }

    private View link(String label, String url) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(13f);
        view.setTextColor(getColor(R.color.accent));
        view.setPadding(dp(18), dp(10), dp(18), dp(10));
        view.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception e) {
                Toast.makeText(this, url, Toast.LENGTH_LONG).show();
            }
        });
        return view;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}

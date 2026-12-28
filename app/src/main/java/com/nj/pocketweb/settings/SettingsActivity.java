package com.nj.pocketweb.settings;

import com.nj.pocketweb.R;
import com.nj.pocketweb.storage.Storage;
import com.nj.pocketweb.update.UpdateChecker;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.MenuItem;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.view.ViewGroup;
import android.widget.TextView;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.nj.pocketweb.export.ApkExporter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.KeyStore;

/** Theme, runtime ports, update check and storage information. */
public class SettingsActivity extends AppCompatActivity {

    private EditText serverPortField;
    private EditText phpPort;
    private TextView updateStatus;
    private TextView currentVersion;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.nj.pocketweb.settings.Settings.applyAccent(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        toolbar.setNavigationOnClickListener(v -> finish());

        serverPortField = findViewById(R.id.apache_port);
        phpPort = findViewById(R.id.php_port);
        updateStatus = findViewById(R.id.update_status);
        currentVersion = findViewById(R.id.current_version);

        serverPortField.setText(String.valueOf(Settings.serverPort(this)));
        phpPort.setText(String.valueOf(Settings.phpPort(this)));
        currentVersion.setText("v" + UpdateChecker.currentVersion());

        findViewById(R.id.storage_path).post(() -> ((TextView) findViewById(R.id.storage_path))
                .setText(Storage.ensureRoot(this).getAbsolutePath()));

        ((TextView) findViewById(R.id.about_text)).setText(
                "PocketWeb IDE v" + UpdateChecker.currentVersion()
                        + "\nPHP, Node.js and Python runtimes on the phone.");

        // Five taps on the version open the debug menu (PIN asked). The browser link is gone.
        View versionTap = findViewById(R.id.about_text);
        versionTap.setOnClickListener(new View.OnClickListener() {
            private int taps;
            private long firstTap;

            @Override
            public void onClick(View v) {
                long now = System.currentTimeMillis();
                if (now - firstTap > 4000) {
                    taps = 0;
                    firstTap = now;
                }
                taps++;
                if (taps >= 5) {
                    taps = 0;
                    if (com.nj.pocketweb.auth.AuthStore.currentUser(SettingsActivity.this) == null) {
                        // Not signed in: the debug menu stays closed, and the refusal is logged.
                        com.nj.pocketweb.Sounds.play(SettingsActivity.this,
                                com.nj.pocketweb.Sounds.ERROR);
                        new AlertDialog.Builder(SettingsActivity.this)
                                .setTitle("Debug menu")
                                .setMessage("Unspecified reason (e65)")
                                .setPositiveButton("OK", null)
                                .show();
                        new Thread(() -> com.nj.pocketweb.cloud.SupabaseAuth.debugLogAdd(
                                SettingsActivity.this, "", com.nj.pocketweb.DeviceId.get(
                                        SettingsActivity.this)), "debug-log").start();
                        return;
                    }
                    openDebugPin();
                } else if (taps >= 3) {
                    Toast.makeText(SettingsActivity.this, (5 - taps) + " more taps...",
                            Toast.LENGTH_SHORT).show();
                }
            }
        });

        int logRowId = getResources().getIdentifier("row_php_log", "id", getPackageName());
        View logRow = logRowId == 0 ? null : findViewById(logRowId);
        if (logRow != null) {
            logRow.setOnClickListener(v -> showPhpErrorLog());
        }

        setupEditorChoice();
        int premiumId = getResources().getIdentifier("row_premium", "id", getPackageName());
        View premiumRow = premiumId == 0 ? null : findViewById(premiumId);
        if (premiumRow != null) {
            android.widget.TextView premiumValue = findViewById(
                    getResources().getIdentifier("premium_value", "id", getPackageName()));
            if (premiumValue != null) {
                premiumValue.setText(com.nj.pocketweb.auth.AuthStore.isPremium(this)
                        ? "Premium active" : "Free plan");
            }
            premiumRow.setOnClickListener(v -> {
                if (com.nj.pocketweb.auth.AuthGate.requireSignIn(this, "Premium")) {
                    Toast.makeText(this,
                            com.nj.pocketweb.auth.AuthStore.isPremium(this)
                                    ? "Premium is active on this account"
                                    : "Premium arrives in a later update",
                            Toast.LENGTH_SHORT).show();
                }
            });
        }
        setupPhp();

        setupThemeGroup();
        setupAccentRow();
        setupSounds();
        setupPorts();
        setupUpdateRow();
    }




    /** Refreshes the server PIN, then asks for it. */
    private void openDebugPin() {
        new Thread(() -> {
            // The PIN lives on the server (app_config -> debug_pin); refresh it before asking.
            com.nj.pocketweb.cloud.RemoteConfig.refresh(this);
            runOnUiThread(this::askDebugPin);
        }, "debug-pin").start();
    }

    private void askDebugPin() {
        {
            EditText pin = new EditText(this);
            pin.setInputType(InputType.TYPE_CLASS_NUMBER);
            pin.setHint("4 digit PIN");
            pin.setMaxLines(1);
            android.text.InputFilter[] filters = {new android.text.InputFilter.LengthFilter(4)};
            pin.setFilters(filters);
            int pad = (int) (16 * getResources().getDisplayMetrics().density);
            pin.setPadding(pad, pad, pad, pad);

            new AlertDialog.Builder(this)
                    .setTitle("Debug menu")
                    .setMessage("Enter the debug PIN")
                    .setView(pin)
                    .setPositiveButton("Unlock", (d, w) -> {
                        String entered = pin.getText().toString().trim();
                        String expected = com.nj.pocketweb.cloud.RemoteConfig.debugPin(this);
                        if (expected.equals(entered)) {
                            // Every open is recorded on the server with the signed-in account.
                            String actor = com.nj.pocketweb.auth.AuthStore.currentUser(this);
                            new Thread(() -> com.nj.pocketweb.cloud.SupabaseAuth.debugLogAdd(
                                    this, actor, com.nj.pocketweb.DeviceId.get(this)),
                                    "debug-log").start();
                            startActivity(new Intent(this,
                                    com.nj.pocketweb.debug.DebugActivity.class));
                        } else {
                            Toast.makeText(this, "Wrong PIN", Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        }
    }

    /** Lets the user pick which editor opens a file. */
    private void setupEditorChoice() {
        int rowId = getResources().getIdentifier("row_editor", "id", getPackageName());
        int valueId = getResources().getIdentifier("editor_mode_value", "id", getPackageName());
        if (rowId == 0 || valueId == 0) {
            return;
        }
        View row = findViewById(rowId);
        android.widget.TextView value = findViewById(valueId);
        value.setText(labelFor(Settings.editorMode(this)));
        row.setOnClickListener(v -> {
            String[] modes = {Settings.EDITOR_DEFAULT, Settings.EDITOR_PLAIN};
            String[] labels = {"Default (highlighting)", "Plain text (fast)"};
            int current = 0;
            for (int i = 0; i < modes.length; i++) {
                if (modes[i].equals(Settings.editorMode(this))) {
                    current = i;
                }
            }
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Editor engine")
                    .setSingleChoiceItems(labels, current, (dialog, which) -> {
                        Settings.setEditorMode(this, modes[which]);
                        value.setText(labels[which]);
                        dialog.dismiss();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        });
    }

    private String labelFor(String mode) {
        if (Settings.EDITOR_PLAIN.equals(mode)) {
            return "Plain text (fast)";
        }
        return "Default (highlighting)";
    }

    /** Last lines of PocketWeb/logs/php-error.log (and crash.log when it exists). */
    private void showPhpErrorLog() {
        String text;
        try {
            File log = new File(com.nj.pocketweb.project.ProjectStore.logsRoot(this),
                    "php-error.log");
            if (!log.isFile() || log.length() == 0) {
                text = "No PHP errors logged yet.";
            } else {
                String all = com.nj.pocketweb.project.ProjectStore.readText(log);
                String[] lines = all.split("\n");
                int from = Math.max(0, lines.length - 60);
                StringBuilder sb = new StringBuilder();
                for (int i = from; i < lines.length; i++) {
                    sb.append(lines[i]).append('\n');
                }
                text = sb.toString();
            }
        } catch (Exception e) {
            text = "Could not read the log: " + e.getMessage();
        }
        android.widget.TextView body = new android.widget.TextView(this);
        body.setText(text);
        body.setTextSize(11f);
        body.setTypeface(android.graphics.Typeface.MONOSPACE);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        body.setPadding(pad, pad, pad, pad);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(body);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("PHP error log")
                .setView(scroll)
                .setPositiveButton("Close", null)
                .show();
    }

    private void setupPhp() {
        TextView versionValue = findViewById(R.id.php_version_value);
        EditText memory = findViewById(R.id.php_memory);
        memory.setText(String.valueOf(Settings.phpMemoryMb(this)));
        versionValue.setText(com.nj.pocketweb.runtime.PhpRuntime.describe(this)
                + "  \u00B7  tap to change");

        versionValue.setOnClickListener(v -> {
            String[] versions = com.nj.pocketweb.runtime.PhpRuntime.knownVersions();
            String[] labels = new String[versions.length];
            for (int i = 0; i < versions.length; i++) {
                labels[i] = versions[i] + (com.nj.pocketweb.runtime.PhpRuntime
                        .isInstalled(this, versions[i]) ? "  (in PocketWeb/config)" : "  (bundled)");
            }
            new AlertDialog.Builder(this)
                    .setTitle("PHP version")
                    .setItems(labels, (d, which) -> {
                        Settings.setPhpVersion(this, versions[which]);
                        versionValue.setText(com.nj.pocketweb.runtime.PhpRuntime.describe(this)
                                + "  \u00B7  tap to change");
                        if (!com.nj.pocketweb.runtime.PhpRuntime.isInstalled(this, versions[which])) {
                            Toast.makeText(this, "Using the bundled php-cgi until a build for "
                                    + versions[which] + " is placed in PocketWeb/config/php/"
                                    + versions[which] + "/", Toast.LENGTH_LONG).show();
                        }
                    })
                    .show();
        });
    }

    private void setupThemeGroup() {
        MaterialButtonToggleGroup group = findViewById(R.id.theme_group);
        int mode = Settings.themeMode(this);
        int checked = mode == Settings.THEME_LIGHT ? R.id.theme_light
                : mode == Settings.THEME_DARK ? R.id.theme_dark : R.id.theme_system;
        group.check(checked);
        group.addOnButtonCheckedListener((g, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            int newMode = checkedId == R.id.theme_light ? Settings.THEME_LIGHT
                    : checkedId == R.id.theme_dark ? Settings.THEME_DARK : Settings.THEME_SYSTEM;
            if (newMode != Settings.themeMode(this)) {
                Settings.setThemeMode(this, newMode);
                recreate();
            }
        });
    }

    /** Event sounds on/off; tapping the switch plays a short confirmation tone. */
    private void setupSounds() {
        android.widget.Switch sw = findViewById(R.id.sw_sounds);
        if (sw == null) {
            return;
        }
        sw.setChecked(Settings.soundsEnabled(this));
        sw.setOnCheckedChangeListener((b, on) -> {
            Settings.setSoundsEnabled(this, on);
            if (on) {
                com.nj.pocketweb.Sounds.play(this, com.nj.pocketweb.Sounds.SUCCESS);
            }
        });
    }

    /** Accent colour picker: six colours, applied through a theme overlay. */
    private void setupAccentRow() {
        View row = findViewById(R.id.row_accent);
        TextView value = findViewById(R.id.accent_value);
        if (row == null || value == null) {
            return;
        }
        value.setText(Settings.ACCENT_NAMES[Settings.accentChoice(this)]);
        row.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Accent colour")
                .setSingleChoiceItems(Settings.ACCENT_NAMES, Settings.accentChoice(this),
                        (d, which) -> {
                            Settings.setAccentChoice(this, which);
                            d.dismiss();
                            recreate();
                        })
                .setNegativeButton("Cancel", null)
                .show());
    }

    private void setupPorts() {
        findViewById(R.id.save_ports).setOnClickListener(v -> {
            Integer apache = parsePort(serverPortField);
            Integer php = parsePort(phpPort);
            if (apache == null) {
                serverPortField.setError("1024-65535");
                return;
            }
            if (php == null) {
                phpPort.setError("1024-65535");
                return;
            }
            if (apache.equals(php)) {
                phpPort.setError("Apache and PHP cannot share a port");
                return;
            }
            String apacheProblem = Settings.portProblem(apache);
            if (apacheProblem != null) {
                serverPortField.setError(apacheProblem);
                return;
            }
            String phpProblem = Settings.portProblem(php);
            if (phpProblem != null) {
                phpPort.setError(phpProblem);
                return;
            }
            if (!Settings.isPortFree(apache)) {
                serverPortField.setError("Port " + apache + " is already in use on this device");
                return;
            }
            int memoryMb;
            try {
                memoryMb = Integer.parseInt(
                        ((EditText) findViewById(R.id.php_memory)).getText().toString().trim());
            } catch (NumberFormatException e) {
                memoryMb = 0;
            }
            if (memoryMb < 16 || memoryMb > 4096) {
                ((EditText) findViewById(R.id.php_memory)).setError("16-4096 MB");
                return;
            }
            Settings.setPhpMemoryMb(this, memoryMb);
            Settings.setApachePort(this, apache);
            Settings.setPhpPort(this, php);
            Toast.makeText(this, "Saved - restart the server to apply", Toast.LENGTH_SHORT).show();
        });

        findViewById(R.id.reset_ports).setOnClickListener(v ->
                new AlertDialog.Builder(this)
                        .setTitle("Reset ports?")
                        .setMessage("Apache back to " + Settings.DEFAULT_SERVER_PORT
                                + ", PHP back to " + Settings.DEFAULT_PHP_PORT + ".")
                        .setPositiveButton("Reset", (d, w) -> {
                            Settings.resetPorts(this);
                            serverPortField.setText(String.valueOf(Settings.serverPort(this)));
                            phpPort.setText(String.valueOf(Settings.phpPort(this)));
                        })
                        .setNegativeButton("Cancel", null)
                        .show());
    }

    private Integer parsePort(EditText field) {
        try {
            int value = Integer.parseInt(field.getText().toString().trim());
            return Settings.isValidPort(value) ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void setupUpdateRow() {
        findViewById(R.id.row_check_update).setOnClickListener(v -> checkForUpdates(false));
    }

    private void checkForUpdates(boolean silent) {
        updateStatus.setText("Checking github.com/" + UpdateChecker.OWNER + "/" + UpdateChecker.REPO + " ...");
        UpdateChecker.check(this, result -> {
            if (result.hasUpdate) {
                updateStatus.setText("Update available: v" + result.latestVersion);
                new AlertDialog.Builder(this)
                        .setTitle("Update available")
                        .setMessage("You have v" + result.currentVersion
                                + ", the latest release is v" + result.latestVersion + ".")
                        .setPositiveButton("Open release", (d, w) -> openUrl(result.downloadUrl))
                        .setNegativeButton("Later", null)
                        .show();
            } else if (result.error != null) {
                updateStatus.setText(result.error);
                if (!silent) {
                    Toast.makeText(this, result.error, Toast.LENGTH_LONG).show();
                }
            } else {
                updateStatus.setText("You are on the latest version (v" + result.currentVersion + ")");
                if (!silent) {
                    Toast.makeText(this, "Up to date", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void openUrl(String url) {
        if (url == null || url.isEmpty()) {
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception ignored) {
            Toast.makeText(this, "No browser installed", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}

package com.pocketstack.ide.settings;

import com.pocketstack.ide.R;
import com.pocketstack.ide.storage.Storage;
import com.pocketstack.ide.update.UpdateChecker;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.MenuItem;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.button.MaterialButtonToggleGroup;

/** Theme, runtime ports, update check and storage information. */
public class SettingsActivity extends AppCompatActivity {

    private EditText apachePort;
    private EditText phpPort;
    private TextView updateStatus;
    private TextView currentVersion;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        toolbar.setNavigationOnClickListener(v -> finish());

        apachePort = findViewById(R.id.apache_port);
        phpPort = findViewById(R.id.php_port);
        updateStatus = findViewById(R.id.update_status);
        currentVersion = findViewById(R.id.current_version);

        apachePort.setText(String.valueOf(Settings.apachePort(this)));
        phpPort.setText(String.valueOf(Settings.phpPort(this)));
        currentVersion.setText("v" + UpdateChecker.currentVersion());

        findViewById(R.id.storage_path).post(() -> ((TextView) findViewById(R.id.storage_path))
                .setText(Storage.ensureRoot(this).getAbsolutePath()));

        ((TextView) findViewById(R.id.about_text)).setText(
                "PocketStack BETA v" + UpdateChecker.currentVersion()
                        + "\nApache + PHP, Node.js and Python runtimes on the phone."
                        + "\n\nTap to open the project page on GitHub.");

        findViewById(R.id.about_text).setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/" + UpdateChecker.OWNER + "/" + UpdateChecker.REPO)));
            } catch (Exception ignored) {
                Toast.makeText(this, "No browser installed", Toast.LENGTH_SHORT).show();
            }
        });

        setupThemeGroup();
        setupPorts();
        setupUpdateRow();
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

    private void setupPorts() {
        findViewById(R.id.save_ports).setOnClickListener(v -> {
            Integer apache = parsePort(apachePort);
            Integer php = parsePort(phpPort);
            if (apache == null) {
                apachePort.setError("1024-65535");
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
            Settings.setApachePort(this, apache);
            Settings.setPhpPort(this, php);
            Toast.makeText(this, "Saved - restart the server to apply", Toast.LENGTH_SHORT).show();
        });

        findViewById(R.id.reset_ports).setOnClickListener(v ->
                new AlertDialog.Builder(this)
                        .setTitle("Reset ports?")
                        .setMessage("Apache back to " + Settings.DEFAULT_APACHE_PORT
                                + ", PHP back to " + Settings.DEFAULT_PHP_PORT + ".")
                        .setPositiveButton("Reset", (d, w) -> {
                            Settings.resetPorts(this);
                            apachePort.setText(String.valueOf(Settings.apachePort(this)));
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

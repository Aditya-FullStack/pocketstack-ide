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

    private EditText apachePort;
    private EditText phpPort;
    private TextView updateStatus;
    private TextView currentVersion;
    private TextView signingStatus;
    private ActivityResultLauncher<String[]> keystorePicker;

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

        signingStatus = findViewById(R.id.signing_status);
        keystorePicker = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(), this::importKeystore);
        findViewById(R.id.row_signing).setOnClickListener(v -> keystorePicker.launch(
                new String[]{"application/octet-stream", "application/x-pkcs12", "*/*"}));
        updateSigningStatus();

        setupEditorChoice();
        int premiumId = getResources().getIdentifier("row_premium", "id", getPackageName());
        View premiumRow = premiumId == 0 ? null : findViewById(premiumId);
        if (premiumRow != null) {
            premiumRow.setOnClickListener(v -> {
                if (com.nj.pocketweb.auth.AuthGate.requireSignIn(this, "Premium")) {
                    Toast.makeText(this, "Premium arrives in a later update",
                            Toast.LENGTH_SHORT).show();
                }
            });
        }
        setupPhp();

        setupThemeGroup();
        setupPorts();
        setupUpdateRow();
    }

    private void updateSigningStatus() {
        boolean ready = ApkExporter.hasSigningKey(this);
        signingStatus.setText(ready
                ? "Key imported (alias \"" + Settings.signingAlias(this) + "\"). Tap to replace."
                : "No key imported. Exported APKs cannot be signed until you import a .jks/.keystore.");
    }

    private void importKeystore(Uri uri) {
        if (uri == null) {
            return;
        }
        try {
            File dir = new File(getFilesDir(), ApkExporter.KEYSTORE_DIR);
            if (!dir.exists() && !dir.mkdirs()) {
                throw new java.io.IOException("Cannot create " + dir);
            }
            File target = ApkExporter.keystoreFile(this);
            try (InputStream in = getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(target)) {
                if (in == null) {
                    throw new java.io.IOException("Cannot read the selected file");
                }
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                }
            }
            askKeystoreDetails(target);
        } catch (Exception e) {
            Toast.makeText(this, "Import failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** Alias + passwords, validated against the file before they are stored. */
    private void askKeystoreDetails(File store) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        wrap.setPadding(pad, pad / 2, pad, 0);

        EditText alias = new EditText(this);
        alias.setHint("Key alias");
        alias.setText(Settings.signingAlias(this));
        wrap.addView(alias);

        EditText storePass = new EditText(this);
        storePass.setHint("Keystore password");
        storePass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        wrap.addView(storePass);

        EditText keyPass = new EditText(this);
        keyPass.setHint("Key password (blank = same)");
        keyPass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        wrap.addView(keyPass);

        new AlertDialog.Builder(this)
                .setTitle("Signing key")
                .setView(wrap)
                .setPositiveButton("Save", (d, w) -> {
                    String aliasValue = alias.getText().toString().trim();
                    String storeValue = storePass.getText().toString();
                    String keyValue = keyPass.getText().toString().isEmpty()
                            ? storeValue : keyPass.getText().toString();
                    try {
                        KeyStore ks = KeyStore.getInstance("PKCS12");
                        try (InputStream in = new java.io.FileInputStream(store)) {
                            ks.load(in, storeValue.toCharArray());
                        }
                        if (!ks.containsAlias(aliasValue)) {
                            throw new java.io.IOException("No alias \"" + aliasValue + "\" in that keystore");
                        }
                        Settings.setSigning(this, aliasValue, storeValue, keyValue);
                        updateSigningStatus();
                        Toast.makeText(this, "Signing key saved", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Wrong password or alias: " + e.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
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
            String[] modes = {Settings.EDITOR_DEFAULT, Settings.EDITOR_PLAIN,
                    Settings.EDITOR_CODEMIRROR};
            String[] labels = {"Default (highlighting)", "Plain text (fast)", "CodeMirror"};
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
        if (Settings.EDITOR_CODEMIRROR.equals(mode)) {
            return "CodeMirror";
        }
        return "Default (highlighting)";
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
                        .isInstalled(this, versions[i]) ? "  (in PocketStack/config)" : "  (bundled)");
            }
            new AlertDialog.Builder(this)
                    .setTitle("PHP version")
                    .setItems(labels, (d, which) -> {
                        Settings.setPhpVersion(this, versions[which]);
                        versionValue.setText(com.nj.pocketweb.runtime.PhpRuntime.describe(this)
                                + "  \u00B7  tap to change");
                        if (!com.nj.pocketweb.runtime.PhpRuntime.isInstalled(this, versions[which])) {
                            Toast.makeText(this, "Using the bundled php-cgi until a build for "
                                    + versions[which] + " is placed in PocketStack/config/php/"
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
            String apacheProblem = Settings.portProblem(apache);
            if (apacheProblem != null) {
                apachePort.setError(apacheProblem);
                return;
            }
            String phpProblem = Settings.portProblem(php);
            if (phpProblem != null) {
                phpPort.setError(phpProblem);
                return;
            }
            if (!Settings.isPortFree(apache)) {
                apachePort.setError("Port " + apache + " is already in use on this device");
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

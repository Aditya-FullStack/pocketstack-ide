package com.nj.pocketweb.debug;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.nj.pocketweb.R;
import com.nj.pocketweb.auth.AuthStore;
import com.nj.pocketweb.settings.Settings;

import java.util.Map;

/** Hidden tools behind the PIN: server toggles, local data and quick tests. */
public class DebugActivity extends AppCompatActivity {

    private static final String[] PREFS_FILES = {
            "auth", "pocketstack_settings", "cloud_session", "remote_config", "layout",
            "editor_prefs", "ui"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.nj.pocketweb.settings.Settings.applyAccent(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_debug);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        toolbar.setNavigationOnClickListener(v -> finish());

        Switch liveReload = findViewById(R.id.sw_live_reload);
        liveReload.setChecked(Settings.liveReload(this));
        liveReload.setOnCheckedChangeListener((b, on) -> Settings.setLiveReload(this, on));

        Switch dirListing = findViewById(R.id.sw_dir_listing);
        dirListing.setChecked(Settings.directoryListing(this));
        dirListing.setOnCheckedChangeListener((b, on) -> Settings.setDirectoryListing(this, on));

        Switch phpErrors = findViewById(R.id.sw_php_errors);
        phpErrors.setChecked(Settings.phpDisplayErrors(this));
        phpErrors.setOnCheckedChangeListener((b, on) -> {
            Settings.setPhpDisplayErrors(this, on);
            Toast.makeText(this, on ? "Restart the server to see PHP errors"
                    : "PHP errors off", Toast.LENGTH_SHORT).show();
        });

        Switch premium = findViewById(R.id.sw_premium);
        premium.setChecked(Settings.debugPremium(this));
        premium.setOnCheckedChangeListener((b, on) -> {
            // Local-only override: nothing is written to the server lists.
            Settings.setDebugPremium(this, on);
            Toast.makeText(this, on ? "Premium on (this phone only)" : "Premium override off",
                    Toast.LENGTH_SHORT).show();
        });

        Switch ownerAccount = findViewById(R.id.sw_owner_account);
        ownerAccount.setChecked(AuthStore.isOwnerAccount(this));
        ownerAccount.setOnCheckedChangeListener((b, on) -> {
            if (switchesUpdating) {
                return;
            }
            String user = AuthStore.currentUser(this);
            if (!on && user != null
                    && com.nj.pocketweb.cloud.RemoteConfig.isAdminEmail(this, user)) {
                // Removing yourself would lock you out of the owner screen - refuse it.
                switchesUpdating = true;
                b.setChecked(true);
                switchesUpdating = false;
                Toast.makeText(this, "You cannot remove your own owner access",
                        Toast.LENGTH_LONG).show();
                return;
            }
            setList("admin_emails", on, b);
        });

        findViewById(R.id.btn_edit_data).setOnClickListener(v -> pickPrefsFile());
        findViewById(R.id.btn_reset_data).setOnClickListener(v -> confirmReset());
        findViewById(R.id.btn_self_test).setOnClickListener(v -> runSelfTest());
        findViewById(R.id.btn_dummy_projects).setOnClickListener(v -> createDummyProjects());
    }

    /** True while a switch is being set from code, so the listener does not fire again. */
    private boolean switchesUpdating;

    /** Sets a switch without running its listener - this is what stopped the off/on loop. */
    private void setSwitchQuietly(android.widget.CompoundButton source, boolean checked) {
        switchesUpdating = true;
        source.setChecked(checked);
        switchesUpdating = false;
    }

    /** Adds or removes the signed-in name from a server list, then refreshes the cached lists. */
    private void setList(String key, boolean on, android.widget.CompoundButton source) {
        String user = AuthStore.currentUser(this);
        if (user == null) {
            setSwitchQuietly(source, !on);
            Toast.makeText(this, "Sign in first", Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            try {
                com.nj.pocketweb.cloud.SupabaseAuth.adminSetList(this, key, user, on);
                com.nj.pocketweb.cloud.RemoteConfig.refresh(this);
                runOnUiThread(() -> {
                    setSwitchQuietly(source, "admin_emails".equals(key)
                            ? AuthStore.isOwnerAccount(this) : AuthStore.isPremium(this));
                    Toast.makeText(this, key + " " + (on ? "add" : "remove") + ": " + user,
                            Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setSwitchQuietly(source, !on);
                    Toast.makeText(this, "Failed: " + com.nj.pocketweb.NetError.message(e),
                            Toast.LENGTH_LONG).show();
                });
            }
        }, "debug-list").start();
    }

    /** Creates a few throwaway projects so the list, editor and preview can be tested quickly. */
    private void createDummyProjects() {
        String[] types = {com.nj.pocketweb.project.Project.TYPE_HTML,
                com.nj.pocketweb.project.Project.TYPE_PHP,
                com.nj.pocketweb.project.Project.TYPE_NODE,
                com.nj.pocketweb.project.Project.TYPE_PYTHON};
        String stamp = String.valueOf(System.currentTimeMillis() % 10000);
        int made = 0;
        StringBuilder failed = new StringBuilder();
        for (String type : types) {
            String name = "Dummy " + type + " " + stamp;
            try {
                com.nj.pocketweb.project.ProjectStore.create(this, name, type);
                made++;
            } catch (Exception e) {
                failed.append(type).append(": ").append(e.getMessage()).append('\n');
            }
        }
        String msg = made + " dummy project(s) created";
        if (failed.length() > 0) {
            msg += "\n" + failed;
        }
        new AlertDialog.Builder(this)
                .setTitle("Dummy projects")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show();
    }

    // ---- local data --------------------------------------------------------

    private void pickPrefsFile() {
        new AlertDialog.Builder(this)
                .setTitle("Local data")
                .setItems(PREFS_FILES, (d, which) -> showPrefs(PREFS_FILES[which]))
                .setNegativeButton("Close", null)
                .show();
    }

    private void showPrefs(String file) {
        SharedPreferences prefs = getSharedPreferences(file, MODE_PRIVATE);
        Map<String, ?> all = prefs.getAll();
        if (all.isEmpty()) {
            Toast.makeText(this, file + " is empty", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] keys = all.keySet().toArray(new String[0]);
        String[] labels = new String[keys.length];
        for (int i = 0; i < keys.length; i++) {
            labels[i] = keys[i] + " = " + all.get(keys[i]);
        }
        new AlertDialog.Builder(this)
                .setTitle(file)
                .setItems(labels, (d, which) -> editValue(file, keys[which]))
                .setNeutralButton("Close", null)
                .show();
    }

    private void editValue(String file, String key) {
        SharedPreferences prefs = getSharedPreferences(file, MODE_PRIVATE);
        Object current = prefs.getAll().get(key);
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        field.setText(current == null ? "" : String.valueOf(current));
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        field.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(this)
                .setTitle(key)
                .setView(field)
                .setPositiveButton("Save", (d, w) -> {
                    prefs.edit().putString(key, field.getText().toString()).apply();
                    Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("Delete", (d, w) -> {
                    prefs.edit().remove(key).apply();
                    Toast.makeText(this, "Deleted", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmReset() {
        new AlertDialog.Builder(this)
                .setTitle("Reset local data")
                .setMessage("Clears the sign-in record, premium flag and server toggles on this phone. "
                        + "Projects are not touched.")
                .setPositiveButton("Reset", (d, w) -> {
                    for (String file : PREFS_FILES) {
                        getSharedPreferences(file, MODE_PRIVATE).edit().clear().apply();
                    }
                    Toast.makeText(this, "Local data cleared", Toast.LENGTH_SHORT).show();
                    recreate();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ---- tests -------------------------------------------------------------

    private void runSelfTest() {
        StringBuilder report = new StringBuilder();
        report.append("server port ").append(Settings.serverPort(this)).append(
                Settings.isPortFree(Settings.serverPort(this)) ? "  free" : "  in use");
        report.append("\nphp port ").append(Settings.phpPort(this)).append(
                Settings.isPortFree(Settings.phpPort(this)) ? "  free" : "  in use");
        report.append("\nstorage ").append(com.nj.pocketweb.storage.Storage.ensureRoot(this)
                .getAbsolutePath());
        report.append("\nprojects ").append(
                com.nj.pocketweb.project.ProjectStore.list(this).size());
        report.append("\npremium ").append(AuthStore.isPremium(this));
        report.append("\nowner account ").append(AuthStore.isOwnerAccount(this));
        report.append("\nsigned in as ").append(AuthStore.currentUser(this));
        report.append("\nversion ").append(com.nj.pocketweb.update.UpdateChecker.currentVersion());

        TextView body = new TextView(this);
        body.setText(report.toString());
        body.setTextSize(12f);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        body.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this)
                .setTitle("Self-test")
                .setView(body)
                .setPositiveButton("Close", null)
                .show();
    }
}

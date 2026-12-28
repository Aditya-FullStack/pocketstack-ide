package com.nj.pocketweb.auth;

import android.os.Bundle;
import android.text.TextUtils;
import android.widget.EditText;
import android.widget.TextView;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.nj.pocketweb.R;

/** Account screen: local sign-in now, sign-up and social buttons are placeholders. */
public class SignInActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.nj.pocketweb.settings.Settings.applyAccent(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_signin);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());


        View signedInPanel = findViewById(R.id.signed_in_panel);
        View signInForm = findViewById(R.id.signin_form);
        View avatar = findViewById(R.id.avatar);
        TextView signInTitle = findViewById(R.id.signin_title);
        TextView welcome = findViewById(R.id.welcome);
        EditText username = findViewById(R.id.username);
        EditText password = findViewById(R.id.password);

        String current = AuthStore.currentUser(this);
        if (current != null) {
            signedInPanel.setVisibility(View.VISIBLE);
            signInForm.setVisibility(View.GONE);
            avatar.setVisibility(View.GONE);
            signInTitle.setVisibility(View.GONE);
            welcome.setText("Signed in as " + current);
            android.widget.ImageView verified = findViewById(R.id.welcome_verified);
            if (verified != null) {
                verified.setVisibility(View.GONE);
            }
            if (com.nj.pocketweb.cloud.SupabaseAuth.isAdmin(this)) {
                // Owner: the verified tick sits at the end of the name (a compound drawable keeps
                // it visible even when the long email wraps onto a second line).
                welcome.setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.ic_verified, 0);
                welcome.setCompoundDrawablePadding((int) (6 * getResources()
                        .getDisplayMetrics().density));
                applyRainbow(welcome);
            }
        } else {
            signedInPanel.setVisibility(View.GONE);
            signInForm.setVisibility(View.VISIBLE);
            avatar.setVisibility(View.VISIBLE);
            signInTitle.setVisibility(View.VISIBLE);
        }

        android.view.View google = findViewById(R.id.btn_google);
        if (google != null) {
            google.setOnClickListener(v -> {
                try {
                    com.nj.pocketweb.cloud.SupabaseAuth.start(this);
                } catch (Exception e) {
                    Toast.makeText(this, "Google sign-in unavailable: " + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                }
            });
        }

        findViewById(R.id.btn_logout).setOnClickListener(v -> {
            com.nj.pocketweb.cloud.SupabaseAuth.signOut(this);
            AuthStore.signOut(this);
            com.nj.pocketweb.Sounds.play(this, com.nj.pocketweb.Sounds.TAP);
            Toast.makeText(this, "Logged out", Toast.LENGTH_SHORT).show();
            recreate();
        });

        handleCloudRedirect(getIntent());

        View manage = findViewById(R.id.btn_manage_accounts);
        if (manage != null) {
            if (com.nj.pocketweb.cloud.SupabaseAuth.isAdmin(this)) {
                manage.setVisibility(View.VISIBLE);
                manage.setOnClickListener(v -> openAccountManager());
            } else {
                manage.setVisibility(View.GONE);
            }
        }

        findViewById(R.id.btn_login).setOnClickListener(v -> {
            String user = username.getText().toString().trim();
            String pass = password.getText().toString();
            if (TextUtils.isEmpty(user) || TextUtils.isEmpty(pass)) {
                Toast.makeText(this, "Enter username and password", Toast.LENGTH_SHORT).show();
                return;
            }
            new Thread(() -> {
                try {
                    String owner = com.nj.pocketweb.cloud.SupabaseAuth.loginWithPassword(
                            this, user, pass);
                    if (owner != null) {
                        // Premium and owner status come from the server lists: fetch them here,
                        // on the worker thread, before the screen redraws.
                        com.nj.pocketweb.cloud.RemoteConfig.refresh(this);
                    }
                    runOnUiThread(() -> {
                        if (owner != null) {
                            AuthStore.signIn(this, user, owner);
                            AuthStore.setSecret(this, pass);
                            com.nj.pocketweb.Sounds.play(this,
                                    com.nj.pocketweb.Sounds.SUCCESS);
                            Toast.makeText(this, "Welcome, " + user, Toast.LENGTH_SHORT).show();
                            recreate();
                        } else {
                            com.nj.pocketweb.Sounds.play(this,
                                    com.nj.pocketweb.Sounds.ERROR);
                            password.setError("Wrong username or password");
                        }
                    });
                } catch (Exception e) {
                    final String msg = com.nj.pocketweb.NetError.message(e);
                    runOnUiThread(() -> Toast.makeText(this,
                            "Login failed: " + msg, Toast.LENGTH_LONG).show());
                }
            }).start();
        });

    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        handleCloudRedirect(intent);
    }

    /** Comes back from the Google consent screen with the Supabase session in the URL fragment. */
    /** Main owner only: list, add, edit and remove app accounts. */
    private void openAccountManager() {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Accounts")
                .setItems(new String[]{"Account list", "Add account", "Cloud backups",
                        "Debug menu opens", "Device bans", "Tamper reports"},
                        (d, which) -> {
                    if (which == 0) {
                        startActivity(new android.content.Intent(this,
                                AccountListActivity.class));
                    } else if (which == 1) {
                        editAccount(null, null, false);
                    } else if (which == 2) {
                        openBackupManager();
                    } else if (which == 3) {
                        openDebugLog();
                    } else if (which == 4) {
                        openBanManager();
                    } else {
                        openTamperLog();
                    }
                })
                .setNeutralButton("Close", null)
                .show();
    }

    /** Main owner only: who opened the debug menu, from which device and when. */
    private void openDebugLog() {
        new Thread(() -> {
            try {
                java.util.List<String[]> rows =
                        com.nj.pocketweb.cloud.SupabaseAuth.adminDebugLog(this);
                if (rows.isEmpty()) {
                    runOnUiThread(() -> Toast.makeText(this, "No debug menu opens yet",
                            Toast.LENGTH_SHORT).show());
                    return;
                }
                String[] labels = new String[rows.size()];
                for (int i = 0; i < rows.size(); i++) {
                    String[] r = rows.get(i);
                    labels[i] = (r[0].isEmpty() ? "(not signed in)" : r[0]) + "  \u00B7  "
                            + r[1] + "  \u00B7  " + r[2];
                }
                runOnUiThread(() -> new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("Debug menu opens")
                        .setItems(labels, (d, which) -> {
                            String[] r = rows.get(which);
                            confirmBanDevice(r[1], r[0]);
                        })
                        .setNeutralButton("Close", null)
                        .show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Cannot load debug log: " + com.nj.pocketweb.NetError.message(e),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    /** Main owner only: APK hashes the server did not accept (tampered or re-signed builds). */
    private void openTamperLog() {
        new Thread(() -> {
            try {
                java.util.List<String[]> rows =
                        com.nj.pocketweb.cloud.SupabaseAuth.adminTamperLog(this);
                if (rows.isEmpty()) {
                    runOnUiThread(() -> Toast.makeText(this, "No tamper reports",
                            Toast.LENGTH_SHORT).show());
                    return;
                }
                String[] labels = new String[rows.size()];
                for (int i = 0; i < rows.size(); i++) {
                    String[] r = rows.get(i);
                    labels[i] = r[1] + "  \u00B7  v" + r[3] + "  \u00B7  " + r[4];
                }
                runOnUiThread(() -> new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("Tamper reports")
                        .setItems(labels, (d, which) -> {
                            String[] r = rows.get(which);
                            confirmBanDevice(r[0], "tampered apk");
                        })
                        .setNeutralButton("Close", null)
                        .show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Cannot load tamper reports: " + com.nj.pocketweb.NetError.message(e),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    /** Main owner only: ban / extend / remove a device ban. */
    private void openBanManager() {
        new Thread(() -> {
            try {
                java.util.List<String[]> rows =
                        com.nj.pocketweb.cloud.SupabaseAuth.adminListBans(this);
                String[] labels = new String[rows.size() + 1];
                labels[0] = "Ban a device id";
                for (int i = 0; i < rows.size(); i++) {
                    String[] r = rows.get(i);
                    labels[i + 1] = r[0] + "  \u00B7  " + (r[2].equals("true") ? "BANNED" : "off")
                            + (r[1].isEmpty() ? "" : "  \u00B7  " + r[1])
                            + (r[5].isEmpty() ? "" : "  \u00B7  until " + r[5]);
                }
                runOnUiThread(() -> new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("Device bans")
                        .setItems(labels, (d, which) -> {
                            if (which == 0) {
                                promptBanDevice();
                            } else {
                                editBan(rows.get(which - 1));
                            }
                        })
                        .setNeutralButton("Close", null)
                        .show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Cannot load bans: " + com.nj.pocketweb.NetError.message(e),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void promptBanDevice() {
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);

        EditText device = new EditText(this);
        device.setHint("Device id");
        box.addView(device);

        EditText reason = new EditText(this);
        reason.setHint("Reason");
        box.addView(reason);

        EditText days = new EditText(this);
        days.setHint("Days (0 = until removed)");
        days.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.addView(days);

        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Ban a device")
                .setView(box)
                .setPositiveButton("Ban", (d, w) -> {
                    String id = device.getText().toString().trim();
                    if (id.isEmpty()) {
                        return;
                    }
                    int d2 = 0;
                    try {
                        d2 = Integer.parseInt(days.getText().toString().trim());
                    } catch (NumberFormatException ignored) {
                    }
                    final int p_days = d2;
                    final String p_reason = reason.getText().toString().trim();
                    new Thread(() -> {
                        try {
                            com.nj.pocketweb.cloud.SupabaseAuth.adminSetBan(this, id,
                                    p_reason, p_days);
                            runOnUiThread(() -> Toast.makeText(this, "Device banned",
                                    Toast.LENGTH_SHORT).show());
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this,
                                    "Ban failed: " + com.nj.pocketweb.NetError.message(e),
                                    Toast.LENGTH_LONG).show());
                        }
                    }).start();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmBanDevice(String deviceId, String actor) {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Ban this device")
                .setMessage("Ban the device that opened the debug menu"
                        + (actor.isEmpty() ? "" : " as " + actor) + "?")
                .setPositiveButton("Ban", (d, w) -> new Thread(() -> {
                    try {
                        com.nj.pocketweb.cloud.SupabaseAuth.adminSetBan(this, deviceId,
                                "debug menu", 0);
                        runOnUiThread(() -> Toast.makeText(this, "Device banned",
                                Toast.LENGTH_SHORT).show());
                    } catch (Exception e) {
                        runOnUiThread(() -> Toast.makeText(this,
                                "Ban failed: " + com.nj.pocketweb.NetError.message(e),
                                Toast.LENGTH_LONG).show());
                    }
                }).start())
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Extend, shorten or remove a ban. */
    private void editBan(String[] row) {
        String[] actions = {"Extend by 30 days", "Ban for ever", "Remove ban"};
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(row[0])
                .setItems(actions, (d, which) -> new Thread(() -> {
                    try {
                        if (which == 0) {
                            com.nj.pocketweb.cloud.SupabaseAuth.adminSetBan(this, row[0],
                                    row[1], 30);
                        } else if (which == 1) {
                            com.nj.pocketweb.cloud.SupabaseAuth.adminSetBan(this, row[0],
                                    row[1], 0);
                        } else {
                            com.nj.pocketweb.cloud.SupabaseAuth.adminRemoveBan(this, row[0]);
                        }
                        runOnUiThread(() -> Toast.makeText(this, "Updated",
                                Toast.LENGTH_SHORT).show());
                    } catch (Exception e) {
                        runOnUiThread(() -> Toast.makeText(this,
                                "Failed: " + com.nj.pocketweb.NetError.message(e),
                                Toast.LENGTH_LONG).show());
                    }
                }).start())
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Add (username == null) or edit an account: username, password, enable/disable, delete. */
    /** Main owner only: every cloud backup in the app, with delete. */
    private void openBackupManager() {
        new Thread(() -> {
            try {
                java.util.List<String[]> rows =
                        com.nj.pocketweb.cloud.SupabaseAuth.adminListBackups(this);
                if (rows.isEmpty()) {
                    runOnUiThread(() -> Toast.makeText(this, "No cloud backups yet",
                            Toast.LENGTH_SHORT).show());
                    return;
                }
                String[] labels = new String[rows.size()];
                for (int i = 0; i < rows.size(); i++) {
                    String[] r = rows.get(i);
                    labels[i] = r[2] + "  \u00B7  " + r[1] + "  \u00B7  " + (r[3].equals("0")
                            ? "0 B" : (Integer.parseInt(r[3]) / 1024) + " KB");
                }
                runOnUiThread(() -> new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("Cloud backups")
                        .setItems(labels, (d, which) -> confirmDeleteBackup(rows.get(which)))
                        .setNeutralButton("Close", null)
                        .show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Cannot load backups: " + com.nj.pocketweb.NetError.message(e),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void confirmDeleteBackup(String[] row) {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Delete backup")
                .setMessage(row[2] + " from " + row[1] + "?")
                .setPositiveButton("Delete", (d, w) -> new Thread(() -> {
                    try {
                        com.nj.pocketweb.cloud.SupabaseAuth.adminDeleteBackup(this, row[0]);
                        runOnUiThread(() -> Toast.makeText(this, "Backup deleted",
                                Toast.LENGTH_SHORT).show());
                    } catch (Exception e) {
                        runOnUiThread(() -> Toast.makeText(this,
                                "Delete failed: " + com.nj.pocketweb.NetError.message(e), Toast.LENGTH_LONG).show());
                    }
                }).start())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void editAccount(String username, String password, boolean premium) {
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);

        EditText user = new EditText(this);
        user.setHint("Username");
        user.setText(username == null ? "" : username);
        user.setEnabled(username == null);
        box.addView(user);

        EditText pass = new EditText(this);
        pass.setHint("Password");
        pass.setText(password == null ? "" : password);
        box.addView(pass);

        android.widget.Switch active = new android.widget.Switch(this);
        active.setText("Account active");
        active.setChecked(true);
        box.addView(active);

        android.widget.Switch premiumSwitch = new android.widget.Switch(this);
        premiumSwitch.setText("Premium");
        premiumSwitch.setChecked(premium);
        box.addView(premiumSwitch);

        androidx.appcompat.app.AlertDialog.Builder builder =
                new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(username == null ? "Add account" : "Edit " + username)
                        .setView(box)
                        .setPositiveButton("Save", null)
                        .setNegativeButton("Cancel", null);
        if (username != null) {
            builder.setNeutralButton("Delete", (d, w) -> new Thread(() -> {
                try {
                    com.nj.pocketweb.cloud.SupabaseAuth.adminDeleteUser(this, username);
                    runOnUiThread(() -> Toast.makeText(this, "Deleted " + username,
                            Toast.LENGTH_SHORT).show());
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "Delete failed: " + com.nj.pocketweb.NetError.message(e),
                            Toast.LENGTH_LONG).show());
                }
            }).start());
        }
        androidx.appcompat.app.AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String u = user.getText().toString().trim();
                    String p = pass.getText().toString();
                    if (u.isEmpty() || p.isEmpty()) {
                        Toast.makeText(this, "Username and password are required",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    dialog.dismiss();
                    new Thread(() -> {
                        try {
                            com.nj.pocketweb.cloud.SupabaseAuth.adminSetUser(this, u, p,
                                    active.isChecked());
                            com.nj.pocketweb.cloud.SupabaseAuth.adminSetPremium(this, u,
                                    premiumSwitch.isChecked());
                            runOnUiThread(() -> Toast.makeText(this, "Saved " + u,
                                    Toast.LENGTH_SHORT).show());
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this,
                                    "Save failed: " + com.nj.pocketweb.NetError.message(e), Toast.LENGTH_LONG).show());
                        }
                    }).start();
                }));
        dialog.show();
    }

    /** Paints the text with a rainbow gradient that shifts across its width. */
    private void applyRainbow(TextView view) {
        view.post(() -> {
            float width = Math.max(1f, view.getPaint().measureText(view.getText().toString()));
            android.graphics.LinearGradient gradient = new android.graphics.LinearGradient(
                    0f, 0f, width, 0f,
                    new int[]{0xFFEA4335, 0xFFFBBC05, 0xFF34A853, 0xFF4285F4, 0xFFA142F4},
                    null, android.graphics.Shader.TileMode.CLAMP);
            view.getPaint().setShader(gradient);
            view.invalidate();
        });
    }

    private void handleCloudRedirect(android.content.Intent intent) {
        if (intent == null || intent.getData() == null) {
            return;
        }
        final android.net.Uri data = intent.getData();
        // The code exchange and the profile call are network work: never on the UI thread
        // (NetworkOnMainThreadException has no message, which showed up as "Sign-in failed: null").
        new Thread(() -> {
            try {
                com.nj.pocketweb.cloud.RemoteConfig.refresh(this);
                String email = com.nj.pocketweb.cloud.SupabaseAuth.handleRedirect(
                        this, new android.content.Intent().setData(data));
                runOnUiThread(() -> onCloudResult(email));
            } catch (Exception e) {
                final String message = com.nj.pocketweb.NetError.message(e);
                runOnUiThread(() -> Toast.makeText(this, "Sign-in failed: " + message,
                        Toast.LENGTH_LONG).show());
            }
        }, "google-signin").start();
    }

    private void onCloudResult(String email) {
        if (email == null) {
            Toast.makeText(this, "Sign-in was cancelled", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!AuthStore.isAllowed(this, email)) {
            com.nj.pocketweb.cloud.SupabaseAuth.signOut(this);
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Not available yet")
                    .setMessage("Unspecified Error. Please contact support team")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        AuthStore.signIn(this, email);
        AuthStore.setSecret(this, null);
        Toast.makeText(this, "Signed in as " + email, Toast.LENGTH_SHORT).show();
        recreate();
    }
}

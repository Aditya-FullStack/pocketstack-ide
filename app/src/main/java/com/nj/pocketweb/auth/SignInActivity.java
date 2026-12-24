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
                    runOnUiThread(() -> {
                        if (owner != null) {
                            AuthStore.signIn(this, user, owner);
                            Toast.makeText(this, "Welcome, " + user, Toast.LENGTH_SHORT).show();
                            recreate();
                        } else {
                            password.setError("Wrong username or password");
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this,
                            "Login failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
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
        new Thread(() -> {
            try {
                java.util.List<String[]> rows =
                        com.nj.pocketweb.cloud.SupabaseAuth.adminListUsers(this);
                String[] labels = new String[rows.size() + 1];
                labels[0] = "Add account";
                for (int i = 0; i < rows.size(); i++) {
                    labels[i + 1] = rows.get(i)[0] + "  \u00B7  " + rows.get(i)[2]
                            + (Boolean.parseBoolean(rows.get(i)[3]) ? "" : "  (disabled)");
                }
                runOnUiThread(() -> new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("Accounts")
                        .setItems(labels, (d, which) -> {
                            if (which == 0) {
                                editAccount(null, null);
                            } else {
                                String[] row = rows.get(which - 1);
                                editAccount(row[0], row[1]);
                            }
                        })
                        .setNeutralButton("Close", null)
                        .show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Cannot load accounts: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    /** Add (username == null) or edit an account: username, password, enable/disable, delete. */
    private void editAccount(String username, String password) {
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
                    runOnUiThread(() -> Toast.makeText(this, "Delete failed: " + e.getMessage(),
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
                            runOnUiThread(() -> Toast.makeText(this, "Saved " + u,
                                    Toast.LENGTH_SHORT).show());
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this,
                                    "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
                        }
                    }).start();
                }));
        dialog.show();
    }

    private void handleCloudRedirect(android.content.Intent intent) {
        try {
            String email = com.nj.pocketweb.cloud.SupabaseAuth.handleRedirect(this, intent);
            if (email == null) {
                return;
            }
            if (!AuthStore.isAllowed(email)) {
                com.nj.pocketweb.cloud.SupabaseAuth.signOut(this);
                new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("Not available yet")
                        .setMessage("Sign-in is open to a small group of users while we finish "
                                + "testing. Your account is not on the list yet - it will work "
                                + "for everyone soon.")
                        .setPositiveButton("OK", null)
                        .show();
                return;
            }
            AuthStore.signIn(this, email);
            Toast.makeText(this, "Signed in as " + email, Toast.LENGTH_SHORT).show();
            recreate();
        } catch (Exception e) {
            Toast.makeText(this, "Sign-in failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}

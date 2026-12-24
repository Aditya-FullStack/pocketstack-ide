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

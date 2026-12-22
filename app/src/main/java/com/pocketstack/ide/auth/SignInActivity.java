package com.pocketstack.ide.auth;

import android.os.Bundle;
import android.text.TextUtils;
import android.widget.EditText;
import android.widget.TextView;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.pocketstack.ide.R;

/** Account screen: local sign-in now, sign-up and social buttons are placeholders. */
public class SignInActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_signin);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        EditText username = findViewById(R.id.username);
        EditText password = findViewById(R.id.password);
        TextView hint = findViewById(R.id.hint);

        View signedInPanel = findViewById(R.id.signed_in_panel);
        View signInForm = findViewById(R.id.signin_form);
        View avatar = findViewById(R.id.avatar);
        TextView signInTitle = findViewById(R.id.signin_title);
        TextView welcome = findViewById(R.id.welcome);
        TextView welcomeSub = findViewById(R.id.welcome_sub);

        String current = AuthStore.currentUser(this);
        if (current != null) {
            signedInPanel.setVisibility(View.VISIBLE);
            signInForm.setVisibility(View.GONE);
            avatar.setVisibility(View.GONE);
            signInTitle.setVisibility(View.GONE);
            welcome.setText("Welcome Back ! " + current);
            String owner = AuthStore.currentOwner(this);
            welcomeSub.setText("Owner: " + (owner == null ? "-" : owner)
                    + "  \u00B7  projects you create are attributed to this account");
            hint.setText("Log out to sign in with another account.");
        } else {
            signedInPanel.setVisibility(View.GONE);
            signInForm.setVisibility(View.VISIBLE);
            avatar.setVisibility(View.VISIBLE);
            signInTitle.setVisibility(View.VISIBLE);
            hint.setText("Sign up, Google and Facebook arrive later. "
                    + "The default account is built into the app.");
        }

        findViewById(R.id.btn_logout).setOnClickListener(v -> {
            AuthStore.signOut(this);
            Toast.makeText(this, "Logged out", Toast.LENGTH_SHORT).show();
            recreate();
        });

        findViewById(R.id.btn_login).setOnClickListener(v -> {
            String user = username.getText().toString().trim();
            String pass = password.getText().toString();
            if (TextUtils.isEmpty(user) || TextUtils.isEmpty(pass)) {
                Toast.makeText(this, "Enter username and password", Toast.LENGTH_SHORT).show();
                return;
            }
            if (AuthStore.verify(user, pass)) {
                AuthStore.signIn(this, user);
                Toast.makeText(this, "Welcome, " + user, Toast.LENGTH_SHORT).show();
                finish();
            } else {
                password.setError("Wrong username or password");
            }
        });
    }
}

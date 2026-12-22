package com.pocketstack.ide.auth;

import android.os.Bundle;
import android.text.TextUtils;
import android.widget.EditText;
import android.widget.TextView;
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

        String current = AuthStore.currentUser(this);
        if (current != null) {
            hint.setText("Signed in as " + current + ". Log in again to switch account.");
        } else {
            hint.setText("Sign up, Google and Facebook arrive later. "
                    + "The default account is built into the app.");
        }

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

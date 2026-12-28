package com.nj.pocketweb.auth;

import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.nj.pocketweb.R;

import java.util.ArrayList;
import java.util.List;

/** Owner screen: every app account, laid out as a list with its status and premium state. */
public class AccountListActivity extends AppCompatActivity {

    private LinearLayout rows;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.nj.pocketweb.settings.Settings.applyAccent(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_account_list);

        com.google.android.material.appbar.MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        rows = findViewById(R.id.account_rows);
        load();
    }

    private void load() {
        rows.removeAllViews();
        TextView loading = new TextView(this);
        loading.setText("Loading accounts...");
        loading.setTextColor(getColor(R.color.text_secondary));
        rows.addView(loading);
        new Thread(() -> {
            try {
                List<String[]> accounts =
                        com.nj.pocketweb.cloud.SupabaseAuth.adminListUsers(this);
                runOnUiThread(() -> show(accounts));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    rows.removeAllViews();
                    TextView error = new TextView(this);
                    error.setText("Cannot load accounts: "
                            + com.nj.pocketweb.NetError.message(e));
                    error.setTextColor(getColor(R.color.text_secondary));
                    rows.addView(error);
                });
            }
        }, "account-list").start();
    }

    private void show(List<String[]> accounts) {
        rows.removeAllViews();
        if (accounts.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No accounts yet");
            empty.setTextColor(getColor(R.color.text_secondary));
            rows.addView(empty);
            return;
        }
        for (String[] row : accounts) {
            rows.addView(card(row));
        }
    }

    /** One account card: name, owner, active and premium state. Tap to edit. */
    private View card(String[] row) {
        String username = row[0];
        String owner = row[2];
        boolean active = Boolean.parseBoolean(row[3]);
        boolean premium = Boolean.parseBoolean(row[4]);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(10));
        card.setLayoutParams(lp);
        card.setClickable(true);
        card.setBackgroundResource(R.drawable.bg_card);

        TextView name = new TextView(this);
        name.setText(username);
        name.setTextColor(getColor(R.color.text_primary));
        name.setTextSize(17f);
        card.addView(name);

        TextView meta = new TextView(this);
        meta.setText("Owner: " + owner);
        meta.setTextColor(getColor(R.color.text_secondary));
        meta.setTextSize(12f);
        meta.setPadding(0, dp(4), 0, 0);
        card.addView(meta);

        LinearLayout badges = new LinearLayout(this);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        badges.setPadding(0, dp(8), 0, 0);
        badges.addView(badge(active ? "ACTIVE" : "DISABLED",
                active ? R.color.success : R.color.danger));
        if (premium) {
            badges.addView(badge("PREMIUM", R.color.warn));
        }
        card.addView(badges);

        card.setOnClickListener(v -> editAccount(row[0], row[1], premium, active));
        return card;
    }

    private TextView badge(String text, int colorRes) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(10f);
        view.setTextColor(getColor(colorRes));
        view.setPadding(dp(8), dp(3), dp(8), dp(3));
        view.setBackgroundResource(R.drawable.bg_badge);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(6));
        view.setLayoutParams(lp);
        return view;
    }

    /** Edit one account: password, active, premium, delete. */
    private void editAccount(String username, String password, boolean premium, boolean activeNow) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, pad / 2, pad, 0);

        EditText user = new EditText(this);
        user.setHint("Username");
        user.setText(username == null ? "" : username);
        user.setEnabled(username == null);
        box.addView(user);

        EditText pass = new EditText(this);
        pass.setHint("Password");
        pass.setText(password == null ? "" : password);
        pass.setInputType(InputType.TYPE_CLASS_TEXT);
        box.addView(pass);

        Switch active = new Switch(this);
        active.setText("Account active");
        active.setChecked(activeNow);
        box.addView(active);

        Switch premiumSwitch = new Switch(this);
        premiumSwitch.setText("Premium");
        premiumSwitch.setChecked(premium);
        box.addView(premiumSwitch);

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(username == null ? "Add account" : "Edit " + username)
                .setView(box)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null);
        if (username != null) {
            builder.setNeutralButton("Delete", (d, w) -> new Thread(() -> {
                try {
                    com.nj.pocketweb.cloud.SupabaseAuth.adminDeleteUser(this, username);
                    runOnUiThread(() -> {
                        Toast.makeText(this, "Deleted " + username, Toast.LENGTH_SHORT).show();
                        load();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this,
                            "Delete failed: " + com.nj.pocketweb.NetError.message(e),
                            Toast.LENGTH_LONG).show());
                }
            }).start());
        }
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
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
                            runOnUiThread(() -> {
                                Toast.makeText(this, "Saved " + u, Toast.LENGTH_SHORT).show();
                                load();
                            });
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this,
                                    "Save failed: " + com.nj.pocketweb.NetError.message(e),
                                    Toast.LENGTH_LONG).show());
                        }
                    }).start();
                }));
        dialog.show();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}

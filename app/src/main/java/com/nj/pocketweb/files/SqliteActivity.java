package com.nj.pocketweb.files;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.nj.pocketweb.R;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Read/write viewer for a SQLite database file inside a project. */
public class SqliteActivity extends AppCompatActivity {

    private static final String EXTRA_FILE = "sqlite_file";
    private static final int MAX_ROWS = 200;

    private File file;
    private SQLiteDatabase db;
    private TextView rows;
    private TextView status;
    private EditText sqlInput;
    private LinearLayout tableStrip;

    public static Intent intent(Context ctx, File dbFile) {
        return new Intent(ctx, SqliteActivity.class)
                .putExtra(EXTRA_FILE, dbFile.getAbsolutePath());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        com.nj.pocketweb.settings.Settings.applyAccent(this);
        setContentView(R.layout.activity_sqlite);

        String path = getIntent().getStringExtra(EXTRA_FILE);
        if (path == null) {
            finish();
            return;
        }
        file = new File(path);
        rows = findViewById(R.id.sqlite_rows);
        status = findViewById(R.id.sqlite_status);
        sqlInput = findViewById(R.id.sql_input);
        tableStrip = findViewById(R.id.table_strip);

        androidx.appcompat.widget.Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setTitle(file.getName());
        toolbar.setNavigationOnClickListener(v -> finish());

        findViewById(R.id.btn_run_sql).setOnClickListener(v -> runQuery());
        openDatabase();
    }

    private void openDatabase() {
        try {
            db = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null,
                    SQLiteDatabase.OPEN_READWRITE);
        } catch (Exception e) {
            try {
                db = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null,
                        SQLiteDatabase.OPEN_READONLY);
            } catch (Exception e2) {
                status.setText("Cannot open: " + e2.getMessage());
                rows.setText("");
                return;
            }
        }
        listTables();
    }

    private void listTables() {
        tableStrip.removeAllViews();
        List<String> tables = new ArrayList<>();
        try (Cursor c = db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' "
                        + "ORDER BY name", null)) {
            while (c.moveToNext()) {
                tables.add(c.getString(0));
            }
        } catch (Exception e) {
            status.setText("Cannot read tables: " + e.getMessage());
            return;
        }
        if (tables.isEmpty()) {
            status.setText("No tables yet");
            return;
        }
        for (String table : tables) {
            TextView chip = new TextView(this);
            chip.setText(table);
            chip.setTextSize(13f);
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            chip.setBackgroundResource(R.drawable.bg_chip);
            chip.setTextColor(getColor(R.color.text_primary));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(6));
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                sqlInput.setText("SELECT * FROM \"" + table + "\" LIMIT 200");
                runQuery();
            });
            tableStrip.addView(chip);
        }
        status.setText(tables.size() + " table(s)");
    }

    private void runQuery() {
        String sql = sqlInput.getText().toString().trim();
        if (sql.isEmpty() || db == null) {
            return;
        }
        try {
            if (sql.toUpperCase(java.util.Locale.US).startsWith("SELECT")
                    || sql.toUpperCase(java.util.Locale.US).startsWith("PRAGMA")
                    || sql.toUpperCase(java.util.Locale.US).startsWith("WITH")) {
                showCursor(sql);
            } else {
                db.execSQL(sql);
                status.setText("Done");
                rows.setText("");
                listTables();
            }
        } catch (Exception e) {
            status.setText("Error: " + e.getMessage());
        }
    }

    private void showCursor(String sql) {
        try (Cursor c = db.rawQuery(sql, null)) {
            StringBuilder sb = new StringBuilder();
            String[] names = c.getColumnNames();
            for (int i = 0; i < names.length; i++) {
                if (i > 0) {
                    sb.append(" | ");
                }
                sb.append(names[i]);
            }
            sb.append("\n").append("------------------------------\n");
            int count = 0;
            while (c.moveToNext() && count < MAX_ROWS) {
                for (int i = 0; i < names.length; i++) {
                    if (i > 0) {
                        sb.append(" | ");
                    }
                    sb.append(c.getString(i));
                }
                sb.append('\n');
                count++;
            }
            rows.setText(sb.toString());
            status.setText(count + " row(s)" + (c.moveToNext() ? " (showing first " + MAX_ROWS + ")" : ""));
        } catch (Exception e) {
            status.setText("Error: " + e.getMessage());
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        if (db != null && db.isOpen()) {
            db.close();
        }
        super.onDestroy();
    }
}

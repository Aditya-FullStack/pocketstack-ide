package com.pocketstack.ide;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.Menu;
import android.view.MenuItem;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import java.io.File;
import java.io.IOException;
import java.util.List;

/** HopWeb-style editor screen: file strip, code editor, quick-symbol bar. */
public class EditorActivity extends AppCompatActivity {

    public static final String EXTRA_PROJECT = "project_dir";

    private static final String[] SYMBOLS = {
            "Tab", "<", ">", "/", "=", "\"", "'", "{", "}", "(", ")", "[", "]",
            ";", ":", "$", "#", "&", "|", "+", "-", "*", "."
    };

    private Project project;
    private File currentFile;
    private CodeEditorView editor;
    private LinearLayout fileStrip;
    private TextView titleView;

    public static Intent intent(android.content.Context ctx, File projectDir) {
        return new Intent(ctx, EditorActivity.class).putExtra(EXTRA_PROJECT, projectDir.getAbsolutePath());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_editor);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        titleView = findViewById(R.id.editor_title);
        editor = findViewById(R.id.editor);
        fileStrip = findViewById(R.id.file_strip);

        String dir = getIntent().getStringExtra(EXTRA_PROJECT);
        if (dir == null) {
            finish();
            return;
        }
        project = ProjectStore.load(new File(dir));
        setTitle(project.name);

        buildSymbolBar();
        refreshFileStrip();

        File entry = project.entryFileHandle();
        List<String> files = ProjectStore.files(project);
        if (entry.isFile()) {
            openFile(entry);
        } else if (!files.isEmpty()) {
            openFile(new File(project.dir, files.get(0)));
        }
    }

    private void buildSymbolBar() {
        HorizontalScrollView scroll = findViewById(R.id.symbol_scroll);
        LinearLayout bar = findViewById(R.id.symbol_bar);
        bar.removeAllViews();
        for (String symbol : SYMBOLS) {
            TextView b = new TextView(this);
            b.setText(symbol);
            b.setTextSize(15f);
            b.setTypeface(android.graphics.Typeface.MONOSPACE);
            b.setTextColor(getColor(R.color.symbol_text));
            b.setPadding(dp(14), dp(10), dp(14), dp(10));
            b.setOnClickListener(v -> {
                if (editor == null) {
                    return;
                }
                editor.insertAtCursor("Tab".equals(symbol) ? "    " : symbol);
            });
            bar.addView(b);
        }
        scroll.setVisibility(android.view.View.VISIBLE);
    }

    private void refreshFileStrip() {
        fileStrip.removeAllViews();
        for (String rel : ProjectStore.files(project)) {
            TextView chip = new TextView(this);
            chip.setText(rel);
            chip.setTextSize(12f);
            chip.setPadding(dp(12), dp(8), dp(12), dp(8));
            chip.setTextColor(getColor(R.color.chip_text));
            chip.setOnClickListener(v -> openFile(new File(project.dir, rel)));
            fileStrip.addView(chip);
        }
    }

    private void openFile(File f) {
        if (currentFile != null) {
            save(false);
        }
        currentFile = f;
        try {
            editor.setText(ProjectStore.readText(f));
        } catch (IOException e) {
            Toast.makeText(this, "Cannot read " + f.getName(), Toast.LENGTH_SHORT).show();
        }
        editor.setLanguageFromFile(f.getName());
        editor.setSelection(editor.getText() == null ? 0 : editor.getText().length());
        titleView.setText(f.getName());
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.editor_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home) {
            finish();
            return true;
        }
        if (id == R.id.action_save) {
            save(true);
            return true;
        }
        if (id == R.id.action_new_file) {
            promptNewFile();
            return true;
        }
        if (id == R.id.action_run) {
            runProject();
            return true;
        }
        if (id == R.id.action_export) {
            exportApk();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void save(boolean toast) {
        if (currentFile == null || editor == null) {
            return;
        }
        try {
            ProjectStore.writeText(currentFile, editor.getText() == null ? "" : editor.getText().toString());
            if (toast) {
                Toast.makeText(this, "Saved " + currentFile.getName(), Toast.LENGTH_SHORT).show();
            }
        } catch (IOException e) {
            Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void promptNewFile() {
        EditText input = new EditText(this);
        input.setHint("e.g. pages/about.html");
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("New file")
                .setView(wrap)
                .setPositiveButton("Create", (d, w) -> {
                    String rel = input.getText().toString().trim();
                    if (rel.isEmpty()) {
                        return;
                    }
                    File f = new File(project.dir, rel);
                    try {
                        ProjectStore.writeText(f, "");
                        refreshFileStrip();
                        openFile(f);
                    } catch (IOException e) {
                        Toast.makeText(this, "Cannot create: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void runProject() {
        save(false);
        final AlertDialog progress = new AlertDialog.Builder(this)
                .setMessage("Starting " + project.type + " runtime...")
                .setCancelable(false)
                .create();
        progress.show();
        new Thread(() -> {
            String error = null;
            try {
                RuntimeManager.get(this).start(project);
            } catch (Exception e) {
                error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final String err = error;
            runOnUiThread(() -> {
                progress.dismiss();
                if (err != null) {
                    new AlertDialog.Builder(this)
                            .setTitle("Runtime failed")
                            .setMessage(err)
                            .setPositiveButton("Open console", (d, w) ->
                                    startActivity(PreviewActivity.intent(this, project.dir, true)))
                            .setNegativeButton("Close", null)
                            .show();
                } else {
                    startActivity(PreviewActivity.intent(this, project.dir, false));
                }
            });
        }, "runtime-start").start();
    }

    private void exportApk() {
        save(false);
        final AlertDialog progress = new AlertDialog.Builder(this)
                .setMessage("Building APK on device...")
                .setCancelable(false)
                .create();
        progress.show();
        new Thread(() -> {
            try {
                File apk = ApkExporter.export(this, project);
                runOnUiThread(() -> {
                    progress.dismiss();
                    ApkExporter.promptInstall(this, apk);
                });
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                runOnUiThread(() -> {
                    progress.dismiss();
                    new AlertDialog.Builder(this)
                            .setTitle("Export failed")
                            .setMessage(msg)
                            .setPositiveButton("OK", null)
                            .show();
                });
            }
        }, "apk-export").start();
    }

    @Override
    protected void onPause() {
        save(false);
        super.onPause();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}

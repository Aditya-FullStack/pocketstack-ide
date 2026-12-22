package com.pocketstack.ide;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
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

/** Editor screen: file strip, code editor, find/replace, quick-symbol bar, run and export. */
public class EditorActivity extends AppCompatActivity {

    public static final String EXTRA_PROJECT = "project_dir";

    private static final String PREFS = "editor_prefs";
    private static final String KEY_FONT = "font_sp";
    private static final String KEY_WRAP = "wrap";

    private static final String[] SYMBOLS = {
            "Tab", "<", ">", "/", "=", "\"", "'", "{", "}", "(", ")", "[", "]",
            ";", ":", "$", "#", "&", "|", "+", "-", "*", "."
    };

    private Project project;
    private File currentFile;
    private CodeEditorView editor;
    private LinearLayout fileStrip;
    private TextView titleView;
    private TextView statusBar;
    private LinearLayout findBar;
    private EditText findInput;
    private EditText replaceInput;
    private TextView findCount;

    private String savedText = "";
    private int matchStart = -1;
    private int matchLength = 0;

    public static Intent intent(Context ctx, File projectDir) {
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
        statusBar = findViewById(R.id.status_bar);
        editor = findViewById(R.id.editor);
        fileStrip = findViewById(R.id.file_strip);
        findBar = findViewById(R.id.find_bar);
        findInput = findViewById(R.id.find_input);
        replaceInput = findViewById(R.id.replace_input);
        findCount = findViewById(R.id.find_count);

        String dir = getIntent().getStringExtra(EXTRA_PROJECT);
        if (dir == null) {
            finish();
            return;
        }
        project = ProjectStore.load(new File(dir));
        setTitle(project.name);

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        editor.setTextSizeSp(prefs.getFloat(KEY_FONT, 13f));
        editor.setWrapEnabled(prefs.getBoolean(KEY_WRAP, true));

        buildSymbolBar();
        wireFindBar();
        wireEditorListener();
        refreshFileStrip();

        File entry = project.entryFileHandle();
        List<String> files = ProjectStore.files(project);
        if (entry.isFile()) {
            openFile(entry);
        } else if (!files.isEmpty()) {
            openFile(new File(project.dir, files.get(0)));
        } else {
            updateStatus();
        }
    }

    // ---- chrome -----------------------------------------------------------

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
                if (editor != null) {
                    editor.insertAtCursor("Tab".equals(symbol) ? "    " : symbol);
                }
            });
            bar.addView(b);
        }
        scroll.setVisibility(View.VISIBLE);
    }

    private void refreshFileStrip() {
        fileStrip.removeAllViews();
        for (final String rel : ProjectStore.files(project)) {
            TextView chip = new TextView(this);
            chip.setText(rel);
            chip.setTextSize(12f);
            chip.setPadding(dp(12), dp(8), dp(12), dp(8));
            boolean active = currentFile != null && rel.equals(relativeOf(currentFile));
            chip.setTextColor(active ? 0xFFFFFFFF : getColor(R.color.chip_text));
            chip.setBackgroundResource(active ? R.drawable.bg_chip_active : 0);
            chip.setOnClickListener(v -> openFile(new File(project.dir, rel)));
            chip.setOnLongClickListener(v -> {
                promptFileActions(new File(project.dir, rel));
                return true;
            });
            fileStrip.addView(chip);
        }
    }

    private String relativeOf(File f) {
        return project.dir.toURI().relativize(f.toURI()).getPath();
    }

    private void wireEditorListener() {
        editor.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateTitle();
                updateStatus();
            }
        });
        editor.setOnClickListener(v -> updateStatus());
        editor.setOnKeyListener((v, keyCode, event) -> {
            updateStatus();
            return false;
        });
    }

    private void updateTitle() {
        if (currentFile == null) {
            titleView.setText("No file");
            return;
        }
        boolean dirty = editor.getText() != null && !editor.getText().toString().equals(savedText);
        titleView.setText((dirty ? "\u25CF  " : "") + relativeOf(currentFile));
    }

    private void updateStatus() {
        if (editor == null) {
            return;
        }
        CharSequence text = editor.getText();
        String body = text == null ? "" : text.toString();
        int caret = Math.max(editor.getSelectionStart(), 0);
        int line = 1;
        int col = 1;
        for (int i = 0; i < Math.min(caret, body.length()); i++) {
            if (body.charAt(i) == '\n') {
                line++;
                col = 1;
            } else {
                col++;
            }
        }
        int lines = body.isEmpty() ? 1 : body.split("\n", -1).length;
        statusBar.setText("Ln " + line + ", Col " + col + "   \u00B7   " + editor.getLanguage()
                + "   \u00B7   " + lines + " lines   \u00B7   " + (int) editor.getTextSizeSp() + "sp"
                + (editor.isWrapEnabled() ? "   \u00B7   wrap" : ""));
    }

    // ---- files ------------------------------------------------------------

    private void openFile(File f) {
        if (currentFile != null) {
            save(false);
        }
        currentFile = f;
        try {
            savedText = ProjectStore.readText(f);
        } catch (IOException e) {
            savedText = "";
            Toast.makeText(this, "Cannot read " + f.getName(), Toast.LENGTH_SHORT).show();
        }
        editor.setText(savedText);
        editor.setLanguageFromFile(f.getName());
        editor.resetHistory(savedText);
        if (editor.getText() != null) {
            editor.setSelection(Math.min(editor.getText().length(), 0));
        }
        editor.clearMatchHighlights();
        matchStart = -1;
        updateTitle();
        updateStatus();
        refreshFileStrip();
    }

    private void save(boolean toast) {
        if (currentFile == null || editor == null) {
            return;
        }
        String body = editor.getText() == null ? "" : editor.getText().toString();
        try {
            ProjectStore.writeText(currentFile, body);
            savedText = body;
            updateTitle();
            if (toast) {
                Toast.makeText(this, "Saved " + currentFile.getName(), Toast.LENGTH_SHORT).show();
            }
        } catch (IOException e) {
            Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void promptFileActions(final File f) {
        String[] actions = {"Open", "Rename", "Delete"};
        new AlertDialog.Builder(this)
                .setTitle(relativeOf(f))
                .setItems(actions, (d, which) -> {
                    if (which == 0) {
                        openFile(f);
                    } else if (which == 1) {
                        promptRenameFile(f);
                    } else {
                        confirmDeleteFile(f);
                    }
                })
                .show();
    }

    private void promptRenameFile(final File f) {
        final EditText input = new EditText(this);
        input.setText(relativeOf(f));
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("Rename file")
                .setView(wrap)
                .setPositiveButton("Rename", (d, w) -> {
                    String target = input.getText().toString().trim();
                    if (target.isEmpty() || target.equals(relativeOf(f))) {
                        return;
                    }
                    try {
                        save(false);
                        ProjectStore.renameFile(project, f, target);
                        File moved = new File(project.dir, target);
                        if (currentFile != null && currentFile.equals(f)) {
                            currentFile = moved;
                            savedText = ProjectStore.readText(moved);
                            editor.setLanguageFromFile(moved.getName());
                        }
                        refreshFileStrip();
                        updateTitle();
                    } catch (IOException e) {
                        Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmDeleteFile(final File f) {
        new AlertDialog.Builder(this)
                .setTitle("Delete " + relativeOf(f) + "?")
                .setMessage("This cannot be undone.")
                .setPositiveButton("Delete", (d, w) -> {
                    if (f.delete()) {
                        if (currentFile != null && currentFile.equals(f)) {
                            currentFile = null;
                            savedText = "";
                            editor.setText("");
                            titleView.setText("No file");
                        }
                        refreshFileStrip();
                    } else {
                        Toast.makeText(this, "Could not delete file", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void promptNewFile() {
        final EditText input = new EditText(this);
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
                    if (f.exists()) {
                        Toast.makeText(this, "File already exists", Toast.LENGTH_SHORT).show();
                        return;
                    }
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

    // ---- find and replace -------------------------------------------------

    private void wireFindBar() {
        findViewById(R.id.find_close).setOnClickListener(v -> hideFind());
        findViewById(R.id.find_next).setOnClickListener(v -> find(1));
        findViewById(R.id.find_prev).setOnClickListener(v -> find(-1));
        findViewById(R.id.replace_one).setOnClickListener(v -> replaceCurrent());
        findViewById(R.id.replace_all).setOnClickListener(v -> replaceAll());
        findInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                matchStart = -1;
                find(1);
            }
        });
    }

    private void showFind() {
        findBar.setVisibility(View.VISIBLE);
        findInput.requestFocus();
        String selected = editor.getSelectionStart() == editor.getSelectionEnd() ? "" : selectedText();
        if (!selected.isEmpty() && selected.indexOf('\n') < 0) {
            findInput.setText(selected);
        }
        find(1);
    }

    private void hideFind() {
        findBar.setVisibility(View.GONE);
        editor.clearMatchHighlights();
        matchStart = -1;
        editor.requestFocus();
    }

    private String selectedText() {
        int s = Math.max(editor.getSelectionStart(), 0);
        int e = Math.max(editor.getSelectionEnd(), 0);
        CharSequence t = editor.getText();
        if (t == null || s == e) {
            return "";
        }
        return t.subSequence(Math.min(s, e), Math.max(s, e)).toString();
    }

    private void find(int direction) {
        String query = findInput.getText().toString();
        CharSequence textValue = editor.getText();
        String text = textValue == null ? "" : textValue.toString();
        if (query.isEmpty()) {
            findCount.setText("");
            editor.clearMatchHighlights();
            return;
        }
        int total = countOccurrences(text, query);
        if (total == 0) {
            findCount.setText("0/0");
            editor.clearMatchHighlights();
            return;
        }
        int found;
        if (matchStart >= 0 && text.startsWith(query, matchStart)) {
            found = direction > 0
                    ? indexOrWrap(text, query, matchStart + query.length(), true)
                    : indexOrWrap(text, query, matchStart - 1, false);
        } else {
            int from = direction > 0 ? editor.getSelectionEnd() : editor.getSelectionStart() - query.length();
            found = indexOrWrap(text, query, from, direction > 0);
        }
        if (found < 0) {
            found = direction > 0 ? text.indexOf(query) : text.lastIndexOf(query);
        }
        if (found < 0) {
            findCount.setText("0/" + total);
            return;
        }
        matchStart = found;
        matchLength = query.length();
        editor.setSelection(found, Math.min(found + query.length(), text.length()));
        editor.highlightMatches(query, found, query.length());
        int ordinal = countOccurrences(text.substring(0, found), query) + 1;
        findCount.setText(ordinal + "/" + total);
    }

    private static int indexOrWrap(String text, String query, int from, boolean forward) {
        if (forward) {
            int i = text.indexOf(query, Math.max(from, 0));
            return i >= 0 ? i : text.indexOf(query);
        }
        int i = from < 0 ? -1 : text.lastIndexOf(query, Math.min(from, text.length() - 1));
        return i >= 0 ? i : text.lastIndexOf(query);
    }

    private static int countOccurrences(String text, String query) {
        if (query.isEmpty()) {
            return 0;
        }
        int count = 0;
        int from = 0;
        while (true) {
            int i = text.indexOf(query, from);
            if (i < 0) {
                return count;
            }
            count++;
            from = i + query.length();
        }
    }

    private void replaceCurrent() {
        String query = findInput.getText().toString();
        String replacement = replaceInput.getText().toString();
        CharSequence textValue = editor.getText();
        if (query.isEmpty() || textValue == null) {
            return;
        }
        String text = textValue.toString();
        if (matchStart < 0 || !text.startsWith(query, matchStart)) {
            find(1);
            return;
        }
        editor.getText().replace(matchStart, matchStart + query.length(), replacement);
        matchStart = matchStart + replacement.length();
        find(1);
    }

    private void replaceAll() {
        String query = findInput.getText().toString();
        String replacement = replaceInput.getText().toString();
        CharSequence textValue = editor.getText();
        if (query.isEmpty() || textValue == null) {
            return;
        }
        int hits = countOccurrences(textValue.toString(), query);
        if (hits == 0) {
            findCount.setText("0/0");
            return;
        }
        String replaced = textValue.toString().replace(query, replacement);
        editor.setText(replaced);
        editor.clearMatchHighlights();
        matchStart = -1;
        findCount.setText("replaced " + hits);
        Toast.makeText(this, "Replaced " + hits + " occurrence" + (hits == 1 ? "" : "s"),
                Toast.LENGTH_SHORT).show();
    }

    // ---- menu -------------------------------------------------------------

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
        if (id == R.id.action_find) {
            if (findBar.getVisibility() == View.VISIBLE) {
                hideFind();
            } else {
                showFind();
            }
            return true;
        }
        if (id == R.id.action_undo) {
            if (!editor.undo()) {
                Toast.makeText(this, "Nothing to undo", Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        if (id == R.id.action_redo) {
            if (!editor.redo()) {
                Toast.makeText(this, "Nothing to redo", Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        if (id == R.id.action_new_file) {
            promptNewFile();
            return true;
        }
        if (id == R.id.action_rename_file) {
            if (currentFile != null) {
                promptRenameFile(currentFile);
            }
            return true;
        }
        if (id == R.id.action_delete_file) {
            if (currentFile != null) {
                confirmDeleteFile(currentFile);
            }
            return true;
        }
        if (id == R.id.action_wrap) {
            boolean next = !editor.isWrapEnabled();
            editor.setWrapEnabled(next);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_WRAP, next).apply();
            updateStatus();
            Toast.makeText(this, next ? "Word wrap on" : "Word wrap off", Toast.LENGTH_SHORT).show();
            return true;
        }
        if (id == R.id.action_font_bigger || id == R.id.action_font_smaller) {
            float next = editor.getTextSizeSp() + (id == R.id.action_font_bigger ? 1f : -1f);
            editor.setTextSizeSp(next);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putFloat(KEY_FONT, editor.getTextSizeSp()).apply();
            updateStatus();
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

    // ---- run / export -----------------------------------------------------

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

    @Override
    public void onBackPressed() {
        if (findBar.getVisibility() == View.VISIBLE) {
            hideFind();
            return;
        }
        super.onBackPressed();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}

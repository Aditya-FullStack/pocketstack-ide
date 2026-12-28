package com.nj.pocketweb.editor;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.nj.pocketweb.R;
import com.nj.pocketweb.export.ApkExporter;
import com.nj.pocketweb.preview.PreviewActivity;
import com.nj.pocketweb.project.Project;
import com.nj.pocketweb.settings.Settings;
import com.nj.pocketweb.project.ProjectStore;
import com.nj.pocketweb.runtime.RuntimeManager;
import com.nj.pocketweb.runtime.RuntimeService;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** HopWeb-style editor: tabs, zoomable code view, find/replace and a function bar. */
public class EditorActivity extends AppCompatActivity {

    public static final String EXTRA_PROJECT = "project_dir";
    public static final String EXTRA_FILE = "file_path";

    private static final String PREFS = "editor_prefs";
    private static final String KEY_FONT = "font_sp";

    private static final String[] FUNC_SYMBOLS = {
            "Tab", "\u21B5", "<", ">", "{", "}", "(", ")", "[", "]", "\"", "'", ";", "=", "/",
            ":", ".", "$"
    };
    private static final String[] MORE_SYMBOLS = {
            "$", "#", "&", "|", "=", ";", ":", "\"", "'", "/", "*", "+", "-", ".",
            "?", "!", "@", "%", "^", "~", "\\", ",", "_", "<?php", "?>", "function ", "foreach ", "echo "
    };

    private Project project;
    private final List<File> openFiles = new ArrayList<>();
    private int currentIndex = -1;
    private String savedText = "";

    private CodeEditorView editor;
    private LinearLayout tabStrip;
    private LinearLayout funcBar;
    private TextView titleView;
    private TextView caretLabel;
    private TextView lintLabel;
    private LinearLayout findBar;
    private EditText findInput;
    private EditText replaceInput;
    private TextView findCount;

    private java.util.List<String> htmlTags = new java.util.ArrayList<>();
    private LinearLayout suggestionBar;
    private android.widget.HorizontalScrollView suggestionScroll;
    private int suggestionStart = -1;
    private int suggestionEnd = -1;

    private int matchStart = -1;
    private int matchLength = 0;

    /** Writes the draft 1.5 s after the last keystroke. */
    private final android.os.Handler draftHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable draftTask = new Runnable() {
        @Override
        public void run() {
            File file = currentFile();
            if (file == null || editor == null) {
                return;
            }
            CharSequence text = editor.getText();
            String body = text == null ? "" : text.toString();
            if (!body.equals(savedText)) {
                Drafts.save(EditorActivity.this, file, body);
            }
        }
    };

    public static Intent intent(Context ctx, File projectDir, File file) {
        return new Intent(ctx, EditorActivity.class)
                .putExtra(EXTRA_PROJECT, projectDir.getAbsolutePath())
                .putExtra(EXTRA_FILE, file == null ? null : file.getAbsolutePath());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.nj.pocketweb.settings.Settings.applyAccent(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_editor);

        String dir = getIntent().getStringExtra(EXTRA_PROJECT);
        if (dir == null) {
            finish();
            return;
        }
        project = ProjectStore.load(new File(dir));

        editor = findViewById(R.id.editor);
        if (Settings.EDITOR_PLAIN.equals(Settings.editorMode(this))) {
            editor.setHighlightingEnabled(false);
        }
        tabStrip = findViewById(R.id.tab_strip);
        funcBar = findViewById(R.id.func_bar);
        titleView = findViewById(R.id.editor_title);
        caretLabel = findViewById(R.id.caret_label);
        lintLabel = findViewById(R.id.lint_label);
        findBar = findViewById(R.id.find_bar);
        findInput = findViewById(R.id.find_input);
        replaceInput = findViewById(R.id.replace_input);
        findCount = findViewById(R.id.find_count);
        suggestionBar = findViewById(R.id.suggestion_bar);
        suggestionScroll = findViewById(R.id.suggestion_scroll);
        loadHtmlTags();

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        editor.setTextSizeSp(prefs.getFloat(KEY_FONT, 13f));
        editor.setOnZoomListener(size -> getSharedPreferences(PREFS, MODE_PRIVATE)
                .edit().putFloat(KEY_FONT, size).apply());

        titleView.setText(project.name);
        buildFuncBar();
        wireFindBar();
        wireEditor();
        wireTopBar();

        String filePath = getIntent().getStringExtra(EXTRA_FILE);
        File start = filePath != null ? new File(filePath) : project.entryFileHandle();
        if (!start.isFile()) {
            List<String> files = ProjectStore.files(project);
            start = files.isEmpty() ? null : new File(project.dir, files.get(0));
        }
        if (start != null) {
            openFile(start, true);
        }
    }

    // ---- top bar ----------------------------------------------------------

    private void wireTopBar() {
        findViewById(R.id.btn_undo).setOnClickListener(v -> {
            if (!editor.undo()) {
                Toast.makeText(this, "Nothing to undo", Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.btn_redo).setOnClickListener(v -> {
            if (!editor.redo()) {
                Toast.makeText(this, "Nothing to redo", Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.btn_save).setOnClickListener(v -> save(true));
        findViewById(R.id.btn_more).setOnClickListener(this::showOverflow);
    }

    private void showOverflow(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.inflate(R.menu.editor_overflow);
        menu.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_format) {
                formatDocument();
            } else if (id == R.id.action_jump) {
                jumpToLine();
            } else if (id == R.id.action_find) {
                showFind();
            } else if (id == R.id.action_document) {
                showDocumentInfo();
            } else if (id == R.id.action_close) {
                closeTab(currentIndex);
            } else if (id == R.id.action_close_others) {
                closeOthers();
            } else if (id == R.id.action_close_all) {
                closeAll();
            }
            return true;
        });
        menu.show();
    }

    // ---- function bar -----------------------------------------------------

    private static final java.util.Map<String, String> PAIRS = new java.util.HashMap<>();

    static {
        PAIRS.put("(", ")");
        PAIRS.put("[", "]");
        PAIRS.put("{", "}");
        PAIRS.put("\"", "\"");
        PAIRS.put("'", "'");
    }

    /** Enter keeps the indentation of the current line. */
    private void insertNewLineWithIndent() {
        String text = editor.getText().toString();
        int caret = Math.max(0, Math.min(editor.getSelectionStart(), text.length()));
        int lineStart = text.lastIndexOf('\n', Math.max(0, caret - 1)) + 1;
        StringBuilder indent = new StringBuilder();
        for (int i = lineStart; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ' || c == '\t') {
                indent.append(c);
            } else {
                break;
            }
        }
        editor.insertAtCursor("\n" + indent);
    }

    /** Inserts the opening character and its partner, caret in between. */
    private void insertPair(String open, String close) {
        int caret = editor.getSelectionStart();
        editor.insertAtCursor(open + close);
        if (caret >= 0) {
            editor.setSelection(caret + open.length());
        }
    }

    private void buildFuncBar() {
        funcBar.removeAllViews();
        for (String symbol : FUNC_SYMBOLS) {
            funcBar.addView(glyph(symbol, v -> {
                if ("Tab".equals(symbol)) {
                    editor.insertAtCursor("    ");
                } else if ("\u21B5".equals(symbol)) {
                    insertNewLineWithIndent();
                } else if (PAIRS.containsKey(symbol)) {
                    insertPair(symbol, PAIRS.get(symbol));
                } else {
                    editor.insertAtCursor(symbol);
                }
            }, 17f, false));
        }
        ImageView run = findViewById(R.id.btn_run);
        if (run != null) {
            run.setColorFilter(Settings.accentColor(this));
            run.setOnClickListener(v -> previewCurrentFile());
        }
    }

    private TextView glyph(String label, View.OnClickListener click, float size, boolean accent) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setGravity(Gravity.CENTER);
        view.setTypeface(android.graphics.Typeface.MONOSPACE);
        view.setTextColor(accent ? Settings.accentColor(this) : getColor(R.color.text_primary));
        view.setPadding(dp(13), dp(11), dp(13), dp(11));
        view.setOnClickListener(click);
        return view;
    }


    // ---- tabs -------------------------------------------------------------

    private void openFile(File file, boolean addTab) {
        if (currentIndex >= 0 && currentIndex < openFiles.size()) {
            save(false);
        }
        int existing = indexOf(file);
        if (existing >= 0) {
            currentIndex = existing;
        } else if (addTab) {
            openFiles.add(file);
            currentIndex = openFiles.size() - 1;
        } else {
            openFiles.set(currentIndex, file);
        }
        loadCurrent();
    }

    private int indexOf(File file) {
        for (int i = 0; i < openFiles.size(); i++) {
            if (openFiles.get(i).getAbsolutePath().equals(file.getAbsolutePath())) {
                return i;
            }
        }
        return -1;
    }

    private File currentFile() {
        return currentIndex >= 0 && currentIndex < openFiles.size() ? openFiles.get(currentIndex) : null;
    }

    private void loadCurrent() {
        File file = currentFile();
        if (file == null) {
            editor.setText("");
            savedText = "";
            renderTabs();
            return;
        }
        try {
            savedText = ProjectStore.readText(file);
        } catch (IOException e) {
            savedText = "";
            Toast.makeText(this, "Cannot read " + file.getName(), Toast.LENGTH_SHORT).show();
        }
        String draft = Drafts.read(this, file);
        if (draft != null && !draft.equals(savedText)) {
            final File target = file;
            final String pending = draft;
            new AlertDialog.Builder(this)
                    .setTitle("Unsaved changes")
                    .setMessage("An unsaved draft of " + file.getName()
                            + " was found from an earlier session. Restore it?")
                    .setPositiveButton("Restore", (d, w) -> {
                        editor.setText(pending);
                        editor.setLanguageFromFile(target.getName());
                        editor.resetHistory(pending);
                        savedText = pending;
                    })
                    .setNegativeButton("Discard", (d, w) -> Drafts.clear(this, target))
                    .setCancelable(false)
                    .show();
        }
        editor.setText(savedText);
        editor.setLanguageFromFile(file.getName());
        editor.resetHistory(savedText);
        editor.clearMatchHighlights();
        matchStart = -1;
        renderTabs();
        updateCaret();
        runLint();
    }

    private void renderTabs() {
        tabStrip.removeAllViews();
        for (int i = 0; i < openFiles.size(); i++) {
            final int index = i;
            File file = openFiles.get(i);
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackgroundResource(index == currentIndex ? R.drawable.bg_chip_active : R.drawable.bg_chip);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.setMargins(0, 0, dp(6), dp(6));
            chip.setLayoutParams(params);

            TextView name = new TextView(this);
            name.setText(relativeOf(file));
            name.setTextSize(12f);
            name.setPadding(dp(12), dp(8), dp(6), dp(8));
            name.setTextColor(index == currentIndex ? 0xFFFFFFFF : getColor(R.color.chip_text));
            name.setOnClickListener(v -> {
                if (currentIndex != index) {
                    save(false);
                    currentIndex = index;
                    loadCurrent();
                }
            });
            chip.addView(name);

            TextView close = new TextView(this);
            close.setText("\u00D7");
            close.setTextSize(13f);
            close.setPadding(dp(4), dp(6), dp(10), dp(6));
            close.setTextColor(index == currentIndex ? 0xFFFFFFFF : getColor(R.color.text_secondary));
            close.setOnClickListener(v -> closeTab(index));
            chip.addView(close);

            tabStrip.addView(chip);
        }
    }

    private void closeTab(int index) {
        if (index < 0 || index >= openFiles.size()) {
            return;
        }
        save(false);
        openFiles.remove(index);
        if (openFiles.isEmpty()) {
            currentIndex = -1;
            editor.setText("");
            savedText = "";
            renderTabs();
            return;
        }
        currentIndex = Math.min(index, openFiles.size() - 1);
        loadCurrent();
    }

    private void closeOthers() {
        if (currentIndex < 0) {
            return;
        }
        File keep = openFiles.get(currentIndex);
        save(false);
        openFiles.clear();
        openFiles.add(keep);
        currentIndex = 0;
        loadCurrent();
    }

    private void closeAll() {
        save(false);
        openFiles.clear();
        currentIndex = -1;
        editor.setText("");
        savedText = "";
        renderTabs();
    }

    private String relativeOf(File file) {
        return project.dir.toURI().relativize(file.toURI()).getPath();
    }

    // ---- editing ----------------------------------------------------------

    private void wireEditor() {
        editor.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateCaret();
                updateSuggestions();
                scheduleDraft();
            }
        });
        editor.setOnClickListener(v -> updateCaret());
        editor.setOnKeyListener((v, keyCode, event) -> {
            updateCaret();
            return false;
        });
    }

    /** Queues a draft write for after the typing stops. */
    private void scheduleDraft() {
        draftHandler.removeCallbacks(draftTask);
        draftHandler.postDelayed(draftTask, 1500);
        lintHandler.removeCallbacks(lintTask);
        lintHandler.postDelayed(lintTask, 900);
    }

    private final android.os.Handler lintHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable lintTask = new Runnable() {
        @Override
        public void run() {
            runLint();
        }
    };

    /** Shows the first obvious syntax problem (unbalanced brackets, open string) above the text. */
    private void runLint() {
        if (lintLabel == null || editor == null) {
            return;
        }
        CharSequence value = editor.getText();
        String body = value == null ? "" : value.toString();
        String problem = Lint.check(editor.getLanguage(), body);
        if (problem == null) {
            lintLabel.setVisibility(View.GONE);
        } else {
            lintLabel.setText(problem);
            lintLabel.setVisibility(View.VISIBLE);
        }
    }

    /** Local dictionary shipped in the APK - no network, no lag. */
    private void loadHtmlTags() {
        try (java.io.InputStream in = getAssets().open("html_tags.txt");
             java.io.BufferedReader reader = new java.io.BufferedReader(
                     new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String tag = line.trim();
                if (!tag.isEmpty()) {
                    htmlTags.add(tag);
                }
            }
        } catch (Exception ignored) {
            // No suggestions without the dictionary.
        }
    }

    /** Suggests HTML tags while the caret sits inside a tag name. */
    private void updateSuggestions() {
        if (suggestionScroll == null || htmlTags.isEmpty() || editor == null) {
            return;
        }
        String language = editor.getLanguage();
        if (!"html".equals(language) && !"php".equals(language)) {
            suggestionScroll.setVisibility(View.GONE);
            return;
        }
        CharSequence value = editor.getText();
        if (value == null) {
            suggestionScroll.setVisibility(View.GONE);
            return;
        }
        String text = value.toString();
        int caret = Math.min(Math.max(editor.getSelectionStart(), 0), text.length());
        int start = caret;
        while (start > 0) {
            char c = text.charAt(start - 1);
            if (Character.isLetterOrDigit(c) || c == '-' || c == '/') {
                start--;
            } else {
                break;
            }
        }
        if (start == 0 || text.charAt(start - 1) != '<') {
            suggestionScroll.setVisibility(View.GONE);
            return;
        }
        String word = text.substring(start, caret).toLowerCase(java.util.Locale.US);
        if (word.startsWith("/") || word.length() > 12) {
            suggestionScroll.setVisibility(View.GONE);
            return;
        }
        java.util.List<String> matches = new java.util.ArrayList<>();
        for (String tag : htmlTags) {
            if (tag.startsWith(word) && !tag.equals(word)) {
                matches.add(tag);
                if (matches.size() >= 8) {
                    break;
                }
            }
        }
        if (matches.isEmpty()) {
            suggestionScroll.setVisibility(View.GONE);
            return;
        }
        suggestionStart = start;
        suggestionEnd = caret;
        suggestionBar.removeAllViews();
        for (String tag : matches) {
            TextView chip = new TextView(this);
            chip.setText("<" + tag);
            chip.setTextSize(12f);
            chip.setTypeface(android.graphics.Typeface.MONOSPACE);
            chip.setTextColor(getColor(R.color.symbol_text));
            chip.setPadding(dp(12), dp(8), dp(12), dp(8));
            chip.setOnClickListener(v -> {
                if (suggestionStart >= 0) {
                    editor.getText().replace(suggestionStart, suggestionEnd, tag + ">");
                    editor.setSelection(Math.min(suggestionStart + tag.length() + 1,
                            editor.getText().length()));
                }
                suggestionScroll.setVisibility(View.GONE);
            });
            suggestionBar.addView(chip);
        }
        suggestionScroll.setVisibility(View.VISIBLE);
    }

    private void updateCaret() {
        CharSequence text = editor.getText();
        String body = text == null ? "" : text.toString();
        int caret = Math.min(Math.max(editor.getSelectionStart(), 0), body.length());
        int line = 1;
        int col = 1;
        for (int i = 0; i < caret; i++) {
            if (body.charAt(i) == '\n') {
                line++;
                col = 1;
            } else {
                col++;
            }
        }
        caretLabel.setText(line + ":" + col);
    }

    private void save(boolean toast) {
        com.nj.pocketweb.net.LiveReload.bump();
        File file = currentFile();
        if (file == null || editor == null) {
            return;
        }
        String body = editor.getText() == null ? "" : editor.getText().toString();
        try {
            ProjectStore.writeText(file, body);
            savedText = body;
            Drafts.clear(this, file);
            draftHandler.removeCallbacks(draftTask);
            if (toast) {
                com.nj.pocketweb.Sounds.play(this, com.nj.pocketweb.Sounds.SAVE);
                Toast.makeText(this, "Saved " + file.getName(), Toast.LENGTH_SHORT).show();
            }
        } catch (IOException e) {
            com.nj.pocketweb.Sounds.play(this, com.nj.pocketweb.Sounds.ERROR);
            Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ---- overflow actions -------------------------------------------------

    private void formatDocument() {
        CharSequence value = editor.getText();
        if (value == null) {
            return;
        }
        String text = value.toString();
        File file = currentFile();
        if (file != null && file.getName().endsWith(".json")) {
            try {
                String pretty = text.trim().startsWith("[")
                        ? new org.json.JSONArray(text).toString(2)
                        : new org.json.JSONObject(text).toString(2);
                editor.setText(pretty);
                Toast.makeText(this, "JSON formatted", Toast.LENGTH_SHORT).show();
                return;
            } catch (Exception ignored) {
                // Not valid JSON - fall through to the generic cleanup.
            }
        }
        String[] lines = text.split("\n", -1);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].replace("\t", "    ").replaceAll("[ \\t]+$", "");
            out.append(line);
            if (i < lines.length - 1) {
                out.append('\n');
            }
        }
        editor.setText(out.toString());
        Toast.makeText(this, "Tabs expanded, trailing spaces removed", Toast.LENGTH_SHORT).show();
    }

    private void jumpToLine() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint("Line number");
        LinearLayout wrap = new LinearLayout(this);
        int pad = dp(20);
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("Jump to line")
                .setView(wrap)
                .setPositiveButton("Go", (d, w) -> {
                    try {
                        int line = Integer.parseInt(input.getText().toString().trim());
                        CharSequence text = editor.getText();
                        if (text == null || line < 1) {
                            return;
                        }
                        String body = text.toString();
                        int offset = 0;
                        for (int i = 1; i < line && offset < body.length(); i++) {
                            int next = body.indexOf('\n', offset);
                            if (next < 0) {
                                break;
                            }
                            offset = next + 1;
                        }
                        editor.setSelection(Math.min(offset, body.length()));
                        editor.requestFocus();
                        updateCaret();
                    } catch (NumberFormatException ignored) {
                        // Ignore bad input.
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showDocumentInfo() {
        File file = currentFile();
        if (file == null) {
            Toast.makeText(this, "No file open", Toast.LENGTH_SHORT).show();
            return;
        }
        String body = editor.getText() == null ? "" : editor.getText().toString();
        int lines = body.isEmpty() ? 0 : body.split("\n", -1).length;
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date(file.lastModified()));
        new AlertDialog.Builder(this)
                .setTitle(file.getName())
                .setMessage("Path: " + relativeOf(file)
                        + "\nSize: " + body.length() + " characters"
                        + "\nLines: " + lines
                        + "\nLanguage: " + editor.getLanguage()
                        + "\nModified: " + stamp
                        + "\nZoom: " + (int) editor.getTextSizeSp() + "sp (pinch to change)")
                .setPositiveButton("Close", null)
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
        find(1);
    }

    private void hideFind() {
        findBar.setVisibility(View.GONE);
        editor.clearMatchHighlights();
        matchStart = -1;
        editor.requestFocus();
    }

    private void find(int direction) {
        String query = findInput.getText().toString();
        CharSequence value = editor.getText();
        String text = value == null ? "" : value.toString();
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
        findCount.setText((countOccurrences(text.substring(0, found), query) + 1) + "/" + total);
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
        CharSequence value = editor.getText();
        if (query.isEmpty() || value == null) {
            return;
        }
        String text = value.toString();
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
        CharSequence value = editor.getText();
        if (query.isEmpty() || value == null) {
            return;
        }
        int hits = countOccurrences(value.toString(), query);
        if (hits == 0) {
            findCount.setText("0/0");
            return;
        }
        editor.setText(value.toString().replace(query, replacement));
        editor.clearMatchHighlights();
        matchStart = -1;
        findCount.setText("replaced " + hits);
    }

    // ---- run / export -----------------------------------------------------

    /** Runs the project runtime (if needed) and previews the file that is open. */
    private void previewCurrentFile() {
        if (currentIndex < 0 || currentIndex >= openFiles.size()) {
            return;
        }
        final File file = openFiles.get(currentIndex);
        save(false);
        String relative = project.dir.toURI().relativize(file.toURI()).getPath();
        final String path = "/" + relative;
        final AlertDialog progress = new AlertDialog.Builder(this)
                .setMessage(Project.TYPE_PYTHON.equals(project.type)
                        ? "Installing dependencies, then starting Python..."
                        : "Starting " + project.type + " runtime...")
                .setCancelable(false)
                .create();
        progress.show();
        new Thread(() -> {
            String error = null;
            try {
                if (!RuntimeManager.get(this).isRunning()) {
                    RuntimeManager.get(this).start(project);
                    RuntimeService.start(this);
                }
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
                                    startActivity(PreviewActivity.fileIntent(this, project.dir, path,
                                            true)))
                            .setNegativeButton("Close", null)
                            .show();
                } else {
                    startActivity(PreviewActivity.fileIntent(this, project.dir, path, false));
                }
            });
        }, "runtime-start").start();
    }

    private void runProject() {
        save(false);
        final AlertDialog progress = new AlertDialog.Builder(this)
                .setMessage(Project.TYPE_PYTHON.equals(project.type)
                        ? "Installing dependencies, then starting Python..."
                        : "Starting " + project.type + " runtime...")
                .setCancelable(false)
                .create();
        progress.show();
        new Thread(() -> {
            String error = null;
            try {
                RuntimeManager.get(this).start(project);
                RuntimeService.start(this);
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
                    new AlertDialog.Builder(this).setTitle("Export failed").setMessage(msg)
                            .setPositiveButton("OK", null).show();
                });
            }
        }, "apk-export").start();
    }

    @Override
    protected void onPause() {
        save(false);
        draftHandler.removeCallbacks(draftTask);
        lintHandler.removeCallbacks(lintTask);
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

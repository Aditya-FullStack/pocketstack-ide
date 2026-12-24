package com.nj.pocketweb.files;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.nj.pocketweb.R;
import com.nj.pocketweb.editor.EditorActivity;
import com.nj.pocketweb.export.ApkExporter;
import com.nj.pocketweb.preview.PreviewActivity;
import com.nj.pocketweb.project.Project;
import com.nj.pocketweb.project.ProjectStore;
import com.nj.pocketweb.runtime.RuntimeManager;
import com.nj.pocketweb.runtime.RuntimeService;
import com.nj.pocketweb.settings.Settings;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * File browser for one project: server status, publish, and the folder listing.
 * This is the screen you land on after tapping a project; the editor opens from a file.
 */
public class FileBrowserActivity extends AppCompatActivity implements FileAdapter.Listener {

    public static final String EXTRA_PROJECT = "project_dir";

    private Project project;
    private File currentDir;
    private FileAdapter adapter;
    private RecyclerView list;
    private TextView title;
    private TextView pathLabel;
    private TextView serverText;
    private View serverCard;
    private ImageView serverIcon;
    private EditText searchInput;
    private TextView emptyState;
    private int sortMode;
    private ActivityResultLauncher<String[]> importLauncher;

    public static Intent intent(android.content.Context ctx, File projectDir) {
        return new Intent(ctx, FileBrowserActivity.class)
                .putExtra(EXTRA_PROJECT, projectDir.getAbsolutePath());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_files);

        String dir = getIntent().getStringExtra(EXTRA_PROJECT);
        if (dir == null) {
            finish();
            return;
        }
        project = ProjectStore.load(new File(dir));
        currentDir = project.dir;

        title = findViewById(R.id.project_title);
        pathLabel = findViewById(R.id.path_label);
        serverText = findViewById(R.id.server_text);
        serverCard = findViewById(R.id.card_server);
        serverIcon = findViewById(R.id.server_icon);
        searchInput = findViewById(R.id.search_input);
        emptyState = findViewById(R.id.empty_state);

        title.setText(project.name);
        findViewById(R.id.btn_close).setOnClickListener(v -> finish());

        list = findViewById(R.id.file_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new FileAdapter(this);
        list.setAdapter(adapter);

        serverCard.setOnClickListener(v -> previewSite());
        findViewById(R.id.btn_more).setOnClickListener(this::showOverflow);
        findViewById(R.id.card_publish).setOnClickListener(v -> showPublishOptions());

        findViewById(R.id.btn_search).setOnClickListener(v -> toggleSearch());
        findViewById(R.id.btn_share).setOnClickListener(v -> sharePath());
        findViewById(R.id.btn_add).setOnClickListener(v -> newEntryDialog());
        findViewById(R.id.btn_import).setOnClickListener(v -> pickImport());

        importLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(), this::importFrom);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                loadListing();
            }
        });

        loadListing();
        updateServerCard();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadListing();
        updateServerCard();
    }

    // ---- listing ----------------------------------------------------------

    private void loadListing() {
        String query = searchInput.getVisibility() == View.VISIBLE
                ? searchInput.getText().toString().trim() : "";
        List<FileEntry> entries = new ArrayList<>();
        if (query.isEmpty()) {
            File[] children = currentDir.listFiles();
            if (children != null) {
                Arrays.sort(children, (a, b) -> {
                    if (a.isDirectory() != b.isDirectory()) {
                        return a.isDirectory() ? -1 : 1;
                    }
                    return a.getName().compareToIgnoreCase(b.getName());
                });
                sortFiles(children);
                for (File child : children) {
                    if (!ProjectStore.CONFIG.equals(child.getName())) {
                        entries.add(new FileEntry(child));
                    }
                }
            }
            pathLabel.setText(relativePath(currentDir));
        } else {
            collectMatches(project.dir, query.toLowerCase(), entries, 0);
            pathLabel.setText("Search: " + query);
        }
        adapter.submit(entries);
        emptyState.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.section_title))
                .setText(query.isEmpty() ? "Website" : entries.size() + " result"
                        + (entries.size() == 1 ? "" : "s"));
    }

    /** 0 = name, 1 = newest first, 2 = size. */
    private void sortFiles(File[] files) {
        Arrays.sort(files, (a, b) -> {
            if (a.isDirectory() != b.isDirectory()) {
                return a.isDirectory() ? -1 : 1;
            }
            switch (sortMode) {
                case 1:
                    return Long.compare(b.lastModified(), a.lastModified());
                case 2:
                    return Long.compare(b.length(), a.length());
                default:
                    return a.getName().compareToIgnoreCase(b.getName());
            }
        });
    }

    private void showOverflow(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "Project settings");
        menu.getMenu().add(0, 2, 1, RuntimeManager.get(this).isRunning()
                ? "Stop server" : "Start server");
        menu.getMenu().add(0, 3, 2, "Sort: name");
        menu.getMenu().add(0, 4, 3, "Sort: newest");
        menu.getMenu().add(0, 5, 4, "Sort: size");
        menu.getMenu().add(0, 6, 5, "Refresh");
        menu.getMenu().add(0, 7, 6, "Share preview link");
        menu.getMenu().add(0, 8, 7, "Find & replace in project");
        menu.getMenu().add(0, 9, 8, "Push to GitHub");
        menu.getMenu().add(0, 10, 9, "Back up to cloud");
        menu.getMenu().add(0, 11, 10, "Restore from cloud");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    projectSettings();
                    return true;
                case 2:
                    toggleServer();
                    return true;
                case 3:
                    sortMode = 0;
                    loadListing();
                    return true;
                case 4:
                    sortMode = 1;
                    loadListing();
                    return true;
                case 5:
                    sortMode = 2;
                    loadListing();
                    return true;
                case 7:
                    sharePreviewLink();
                    return true;
                case 8:
                    promptProjectReplace();
                    return true;
                case 9:
                    promptGitHubPush();
                    return true;
                case 10:
                    backupToCloud();
                    return true;
                case 11:
                    restoreFromCloud();
                    return true;
                default:
                    loadListing();
                    return true;
            }
        });
        menu.show();
    }

    /** Entry file + port for this project. */
    /** Shares the URL the site is reachable at, so a phone/tablet on the same Wi-Fi can open it. */
    private void sharePreviewLink() {
        int port = Settings.serverPort(this);
        String ip = localIpv4();
        String url = ip == null
                ? "http://127.0.0.1:" + port + "/"
                : "http://" + ip + ":" + port + "/";
        Intent share = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, project.name + " - " + url);
        startActivity(Intent.createChooser(share, "Share preview link"));
    }

    private static String localIpv4() {
        try {
            java.util.Enumeration<java.net.NetworkInterface> interfaces =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                java.net.NetworkInterface iface = interfaces.nextElement();
                if (!iface.isUp() || iface.isLoopback()) {
                    continue;
                }
                java.util.Enumeration<java.net.InetAddress> addresses = iface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    java.net.InetAddress address = addresses.nextElement();
                    if (!address.isLoopbackAddress() && address instanceof java.net.Inet4Address) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
            // No network.
        }
        return null;
    }

    private void promptProjectReplace() {
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);
        final android.widget.EditText find = new android.widget.EditText(this);
        find.setHint("Find");
        box.addView(find);
        final android.widget.EditText replace = new android.widget.EditText(this);
        replace.setHint("Replace with");
        box.addView(replace);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Find & replace in project")
                .setView(box)
                .setPositiveButton("Replace all", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String query = find.getText().toString();
                    if (query.isEmpty()) {
                        find.setError("Enter something to find");
                        return;
                    }
                    String replacement = replace.getText().toString();
                    dialog.dismiss();
                    new Thread(() -> {
                        try {
                            int[] result = ProjectStore.searchReplace(project, query, replacement, true);
                            runOnUiThread(() -> {
                                Toast.makeText(this, result[1] + " replacements in "
                                        + result[0] + " files", Toast.LENGTH_LONG).show();
                                loadListing();
                            });
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this,
                                    "Replace failed: " + e.getMessage(),
                                    Toast.LENGTH_LONG).show());
                        }
                    }).start();
                }));
        dialog.show();
    }

    /** Zips the project and uploads it to Supabase Storage under the signed-in account. */
    private void backupToCloud() {
        if (!com.nj.pocketweb.auth.AuthGate.requireSignIn(this, "Cloud backup")) {
            return;
        }
        Toast.makeText(this, "Uploading backup...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                java.io.File zip = ProjectStore.exportZip(this, project);
                String name = zip.getName();
                String path = com.nj.pocketweb.cloud.SupabaseStorage.upload(this, zip, name);
                runOnUiThread(() -> Toast.makeText(this, "Backed up: " + path,
                        Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Backup failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    /** Lists the backups of this account and imports the one the user picks. */
    private void restoreFromCloud() {
        if (!com.nj.pocketweb.auth.AuthGate.requireSignIn(this, "Cloud restore")) {
            return;
        }
        new Thread(() -> {
            try {
                java.util.List<String[]> rows =
                        com.nj.pocketweb.cloud.SupabaseStorage.list(this);
                if (rows.isEmpty()) {
                    runOnUiThread(() -> Toast.makeText(this, "No backups in this account yet",
                            Toast.LENGTH_LONG).show());
                    return;
                }
                String[] names = new String[rows.size()];
                for (int i = 0; i < rows.size(); i++) {
                    names[i] = rows.get(i)[0];
                }
                runOnUiThread(() -> new AlertDialog.Builder(this)
                        .setTitle("Restore from cloud")
                        .setItems(names, (d, which) -> downloadBackup(names[which]))
                        .setNegativeButton("Cancel", null)
                        .show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Cloud list failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void downloadBackup(String name) {
        Toast.makeText(this, "Downloading " + name, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                String userId = com.nj.pocketweb.cloud.Session.userId(this);
                java.io.File target = new java.io.File(getCacheDir(), "restore-" + name);
                com.nj.pocketweb.cloud.SupabaseStorage.download(this, userId + "/" + name, target);
                Project created = ProjectStore.importZip(this,
                        new java.io.FileInputStream(target), name.replace(".zip", ""));
                //noinspection ResultOfMethodCallIgnored
                target.delete();
                runOnUiThread(() -> Toast.makeText(this, "Restored " + created.name,
                        Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Restore failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void promptGitHubPush() {
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);
        final android.widget.EditText owner = new android.widget.EditText(this);
        owner.setHint("owner");
        owner.setText(Settings.gitOwner(this));
        box.addView(owner);
        final android.widget.EditText repo = new android.widget.EditText(this);
        repo.setHint("repo");
        repo.setText(Settings.gitRepo(this));
        box.addView(repo);
        final android.widget.EditText branch = new android.widget.EditText(this);
        branch.setHint("branch");
        branch.setText(Settings.gitBranch(this));
        box.addView(branch);
        final android.widget.EditText token = new android.widget.EditText(this);
        token.setHint("personal access token (repo scope)");
        token.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(token);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Push to GitHub")
                .setView(box)
                .setPositiveButton("Push", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String o = owner.getText().toString().trim();
                    String r = repo.getText().toString().trim();
                    String b = branch.getText().toString().trim();
                    String t = token.getText().toString().trim();
                    if (o.isEmpty() || r.isEmpty() || t.isEmpty()) {
                        Toast.makeText(this, "Owner, repo and token are required",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Settings.setGit(this, o, r, b.isEmpty() ? "main" : b, t);
                    dialog.dismiss();
                    new Thread(() -> {
                        try {
                            java.util.List<String> log = new java.util.ArrayList<>();
                            com.nj.pocketweb.git.GitHubClient.push(project, o, r,
                                    b.isEmpty() ? "main" : b, t,
                                    "Update from PocketStack", log);
                            runOnUiThread(() -> Toast.makeText(this,
                                    log.isEmpty() ? "Pushed" : log.get(log.size() - 1),
                                    Toast.LENGTH_LONG).show());
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this,
                                    "Push failed: " + e.getMessage(),
                                    Toast.LENGTH_LONG).show());
                        }
                    }).start();
                }));
        dialog.show();
    }

    private void projectSettings() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        wrap.setPadding(pad, dp(8), pad, 0);

        EditText nameField = new EditText(this);
        nameField.setText(project.name);
        nameField.setHint("Project name");
        wrap.addView(nameField);

        EditText entryField = new EditText(this);
        entryField.setText(project.entryFile);
        entryField.setHint("Entry file, e.g. index.php");
        wrap.addView(entryField);

        EditText portField = new EditText(this);
        portField.setText(String.valueOf(project.port));
        portField.setHint("App port (Node/Python only)");
        portField.setInputType(InputType.TYPE_CLASS_NUMBER);
        wrap.addView(portField);

        new AlertDialog.Builder(this)
                .setTitle("Project settings")
                .setView(wrap)
                .setPositiveButton("Save", (d, w) -> {
                    String newName = nameField.getText().toString().trim();
                    if (newName.isEmpty()) {
                        return;
                    }
                    if (ProjectStore.nameExists(this, newName, project)) {
                        Toast.makeText(this, "Another project already uses that name", Toast.LENGTH_LONG).show();
                        return;
                    }
                    project.name = newName;
                    String entry = entryField.getText().toString().trim();
                    if (!entry.isEmpty()) {
                        project.entryFile = entry;
                    }
                    try {
                        int port = Integer.parseInt(portField.getText().toString().trim());
                        if (Settings.isValidPort(port)) {
                            project.port = port;
                        }
                    } catch (NumberFormatException ignored) {
                        // Keep the previous port.
                    }
                    try {
                        ProjectStore.save(project);
                        title.setText(project.name);
                        Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
                    } catch (IOException e) {
                        Toast.makeText(this, "Save failed", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private void collectMatches(File dir, String query, List<FileEntry> out, int depth) {
        if (depth > 8 || out.size() > 300) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        Arrays.sort(children, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File child : children) {
            if (child.isDirectory()) {
                collectMatches(child, query, out, depth + 1);
            } else if (child.getName().toLowerCase().contains(query)
                    && !ProjectStore.CONFIG.equals(child.getName())) {
                out.add(new FileEntry(child));
            }
        }
    }

    private static boolean isImage(String name) {
        String lower = name.toLowerCase(java.util.Locale.US);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".gif") || lower.endsWith(".webp") || lower.endsWith(".bmp")
                || lower.endsWith(".ico") || lower.endsWith(".heic");
    }

    private static boolean isBinary(String name) {
        String lower = name.toLowerCase(java.util.Locale.US);
        return lower.endsWith(".zip") || lower.endsWith(".apk") || lower.endsWith(".aab")
                || lower.endsWith(".jar") || lower.endsWith(".dex") || lower.endsWith(".so")
                || lower.endsWith(".woff") || lower.endsWith(".woff2") || lower.endsWith(".ttf")
                || lower.endsWith(".mp3") || lower.endsWith(".mp4") || lower.endsWith(".pdf")
                || lower.endsWith(".keystore") || lower.endsWith(".jks") || lower.endsWith(".whl");
    }

    private String relativePath(File dir) {
        String rel = project.dir.toURI().relativize(dir.toURI()).getPath();
        return rel.isEmpty() ? "/" : "/" + rel.replaceAll("/$", "");
    }

    @Override
    public void onOpen(FileEntry entry) {
        if (entry.directory) {
            currentDir = entry.file;
            loadListing();
            list.scheduleLayoutAnimation();
        } else if (isImage(entry.name)) {
            startActivity(ImageViewerActivity.intent(this, entry.file));
        } else if (isBinary(entry.name)) {
            Toast.makeText(this, entry.name + " is a binary file - not opened in the editor",
                    Toast.LENGTH_SHORT).show();
        } else {
            startActivity(EditorActivity.intent(this, project.dir, entry.file));
        }
    }

    @Override
    public void onLongPress(FileEntry entry) {
        String[] actions = entry.directory
                ? new String[]{"Open", "Rename", "Delete"}
                : new String[]{"Edit", "Rename", "Delete", "Copy path"};
        new AlertDialog.Builder(this)
                .setTitle(entry.name)
                .setItems(actions, (d, which) -> {
                    if (which == 0) {
                        onOpen(entry);
                    } else if (which == 1) {
                        renameEntry(entry);
                    } else if (which == 2) {
                        deleteEntry(entry);
                    } else {
                        android.content.ClipboardManager clipboard =
                                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        clipboard.setPrimaryClip(
                                android.content.ClipData.newPlainText("path", entry.file.getAbsolutePath()));
                        Toast.makeText(this, "Path copied", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    // ---- file operations --------------------------------------------------

    private void newEntryDialog() {
        String[] actions = {"New file", "New folder"};
        new AlertDialog.Builder(this)
                .setTitle("Create in " + relativePath(currentDir))
                .setItems(actions, (d, which) -> {
                    boolean folder = which == 1;
                    EditText input = new EditText(this);
                    input.setHint(folder ? "folder name" : "file name, e.g. about.php");
                    input.setInputType(InputType.TYPE_CLASS_TEXT);
                    LinearLayout wrap = new LinearLayout(this);
                    int pad = (int) (20 * getResources().getDisplayMetrics().density);
                    wrap.setPadding(pad, pad / 2, pad, 0);
                    wrap.addView(input, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    new AlertDialog.Builder(this)
                            .setTitle(folder ? "New folder" : "New file")
                            .setView(wrap)
                            .setPositiveButton("Create", (dd, ww) -> {
                                String name = input.getText().toString().trim();
                                if (name.isEmpty()) {
                                    return;
                                }
                                File target = new File(currentDir, name);
                                try {
                                    if (folder) {
                                        if (!target.mkdirs()) {
                                            throw new IOException("Could not create folder");
                                        }
                                    } else {
                                        if (target.exists()) {
                                            throw new IOException("Already exists");
                                        }
                                        ProjectStore.writeText(target, "");
                                    }
                                    loadListing();
                                    list.scheduleLayoutAnimation();
                                } catch (IOException e) {
                                    Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                                }
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                })
                .show();
    }

    private void renameEntry(FileEntry entry) {
        EditText input = new EditText(this);
        input.setText(entry.name);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        LinearLayout wrap = new LinearLayout(this);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("Rename")
                .setView(wrap)
                .setPositiveButton("Rename", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty() || name.equals(entry.name)) {
                        return;
                    }
                    File target = new File(entry.file.getParentFile(), name);
                    if (target.exists()) {
                        Toast.makeText(this, "Already exists", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (entry.file.renameTo(target)) {
                        loadListing();
                    } else {
                        Toast.makeText(this, "Rename failed", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void deleteEntry(FileEntry entry) {
        new AlertDialog.Builder(this)
                .setTitle("Delete " + entry.name + "?")
                .setMessage(entry.directory ? "The folder and everything inside it is removed."
                        : "This file is removed from the device.")
                .setPositiveButton("Delete", (d, w) -> {
                    ProjectStore.deleteRecursive(entry.file);
                    loadListing();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void pickImport() {
        importLauncher.launch(new String[]{"*/*"});
    }

    private void importFrom(Uri uri) {
        if (uri == null) {
            return;
        }
        try {
            String name = displayName(uri);
            File target = new File(currentDir, name);
            int n = 2;
            while (target.exists()) {
                int dot = name.lastIndexOf('.');
                String base = dot < 0 ? name : name.substring(0, dot);
                String ext = dot < 0 ? "" : name.substring(dot);
                target = new File(currentDir, base + "-" + n + ext);
                n++;
            }
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) {
                    throw new IOException("Cannot open the selected file");
                }
                ProjectStore.copyStream(in, target);
            }
            loadListing();
            Toast.makeText(this, "Imported " + target.getName(), Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Import failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String displayName(Uri uri) {
        try (android.database.Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String value = cursor.getString(index);
                    if (value != null && !value.isEmpty()) {
                        return value;
                    }
                }
            }
        } catch (Exception ignored) {
            // Fall through to the path segment.
        }
        String path = uri.getLastPathSegment();
        return path == null ? "imported" : path.replaceAll(".*/", "");
    }

    // ---- server / publish -------------------------------------------------

    /** One tap: start the server (if needed) and open the preview. */
    private void previewSite() {
        if (RuntimeManager.get(this).isRunning()) {
            startActivity(PreviewActivity.intent(this, project.dir, false));
            return;
        }
        serverText.setText("Preview Site\nStarting...");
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
                updateServerCard();
                if (err != null) {
                    Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                    startActivity(PreviewActivity.intent(this, project.dir, true));
                } else {
                    startActivity(PreviewActivity.intent(this, project.dir, false));
                }
            });
        }, "preview-site").start();
    }

    private void toggleServer() {
        RuntimeManager runtime = RuntimeManager.get(this);
        if (runtime.isRunning()) {
            runtime.stop();
            RuntimeService.stop(this);
            updateServerCard();
            Toast.makeText(this, "Server stopped", Toast.LENGTH_SHORT).show();
            return;
        }
        serverText.setText("Preview Site\nStarting...");
        new Thread(() -> {
            String error = null;
            try {
                runtime.start(project);
                RuntimeService.start(this);
            } catch (Exception e) {
                error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final String err = error;
            runOnUiThread(() -> {
                updateServerCard();
                if (err != null) {
                    Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                }
            });
        }, "browser-server").start();
    }

    private void updateServerCard() {
        boolean running = RuntimeManager.get(this).isRunning();
        serverCard.setBackgroundResource(running ? R.drawable.bg_status_ok : R.drawable.bg_status_idle);
        serverIcon.setImageResource(running ? R.drawable.ic_check : R.drawable.ic_play);
        serverText.setText(running
                ? "Preview Site\nRunning on " + Settings.serverPort(this)
                : "Preview Site\nTap to start");
        serverText.setTextColor(running ? 0xFFFFFFFF : getColor(R.color.text_primary));
        serverIcon.setColorFilter(running ? 0xFFFFFFFF : getColor(R.color.text_secondary));
    }

    /** Publish website: export an APK now, hosting later. */
    private void showPublishOptions() {
        String[] options = {"Export as APK", "Publish to online (coming soon)"};
        new AlertDialog.Builder(this)
                .setTitle("Publish website")
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        publish();
                    } else if (com.nj.pocketweb.auth.AuthGate.requireSignIn(this,
                            "Publishing online")) {
                        Toast.makeText(this, "Hosting partner arrives in a later update",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void publish() {
        new AlertDialog.Builder(this)
                .setTitle("Publish")
                .setItems(new String[]{"Preview in app", "Export signed APK"}, (d, which) -> {
                    if (which == 0) {
                        startActivity(PreviewActivity.intent(this, project.dir, false));
                    } else {
                        exportApk();
                    }
                })
                .show();
    }

    private void exportApk() {
        com.nj.pocketweb.export.ExportOptions start =
                com.nj.pocketweb.export.ExportOptions.forProject(project.name, project.entryFile);
        com.nj.pocketweb.export.ExportDialog.show(this, start, this::exportApkWith);
    }

    private void exportApkWith(com.nj.pocketweb.export.ExportOptions options) {
        final AlertDialog progress = new AlertDialog.Builder(this)
                .setMessage("Building APK on device...")
                .setCancelable(false)
                .create();
        progress.show();
        new Thread(() -> {
            try {
                File apk = ApkExporter.export(this, project, options);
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
        }, "browser-export").start();
    }

    private void sharePath() {
        Intent share = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "PocketStack project \"" + project.name + "\"\n"
                        + project.dir.getAbsolutePath());
        startActivity(Intent.createChooser(share, "Share project path"));
    }

    private void toggleSearch() {
        if (searchInput.getVisibility() == View.VISIBLE) {
            searchInput.setText("");
            searchInput.setVisibility(View.GONE);
            loadListing();
        } else {
            searchInput.setVisibility(View.VISIBLE);
            searchInput.requestFocus();
        }
    }

    @Override
    protected void onDestroy() {
        // Leaving the project stops its server, so the next project never inherits it.
        if (isFinishing()) {
            RuntimeManager.get(this).stop();
            RuntimeService.stop(this);
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (currentDir != null && !currentDir.equals(project.dir)) {
            currentDir = currentDir.getParentFile();
            loadListing();
            return;
        }
        super.onBackPressed();
    }
}

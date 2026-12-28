package com.nj.pocketweb;

import com.nj.pocketweb.R;
import com.nj.pocketweb.editor.EditorActivity;
import com.nj.pocketweb.files.FileBrowserActivity;
import com.nj.pocketweb.preview.PreviewActivity;
import com.nj.pocketweb.project.Project;
import com.nj.pocketweb.project.ProjectStore;
import com.nj.pocketweb.project.Templates;
import com.nj.pocketweb.settings.Settings;
import com.nj.pocketweb.settings.SettingsActivity;
import com.nj.pocketweb.storage.Storage;
import com.nj.pocketweb.update.UpdateChecker;
import com.nj.pocketweb.update.Updater;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.GravityCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.floatingactionbutton.FloatingActionButton;

import java.io.IOException;
import java.util.List;

/** Project list. Storage permission, update check, settings, swipe-to-delete. */
public class MainActivity extends AppCompatActivity implements ProjectAdapter.Listener {

    private static final int REQ_LEGACY_STORAGE = 41;
    private static boolean updatePromptShown;

    private ProjectAdapter adapter;
    private android.widget.TextView countLabel;
    private android.widget.EditText searchInput;
    private android.view.View searchRow;
    private final androidx.activity.result.ActivityResultLauncher<String[]> importPicker =
            registerForActivityResult(
                    new androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                    this::onImportPicked);
    private TextView emptyState;
    private Toolbar toolbar;
    private RecyclerView list;
    private boolean storageDialogShowing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.nj.pocketweb.settings.Settings.applyAccent(this);
        super.onCreate(savedInstanceState);
        checkIntegrity();
        setContentView(R.layout.activity_main);

        toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayShowTitleEnabled(false);
        }
        View title = getLayoutInflater().inflate(R.layout.toolbar_title, toolbar, false);
        toolbar.addView(title, new Toolbar.LayoutParams(GravityCompat.START));
        animateBadge(title);

        emptyState = findViewById(R.id.empty_state);

        list = findViewById(R.id.project_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        searchInput = findViewById(R.id.search_input);
        searchRow = findViewById(R.id.search_row);
        android.view.View searchClose = findViewById(R.id.btn_search_close);
        if (searchClose != null) {
            searchClose.setOnClickListener(v -> exitSearchMode());
        }
        if (searchInput != null) {
            searchInput.addTextChangedListener(new android.text.TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void onTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void afterTextChanged(android.text.Editable s) {
                    if (adapter != null) {
                        adapter.setQuery(s == null ? "" : s.toString());
                    }
                }
            });
        }
        androidx.recyclerview.widget.RecyclerView list = findViewById(R.id.project_list);
        if (list != null) {
            list.setItemAnimator(new androidx.recyclerview.widget.DefaultItemAnimator());
        }
        countLabel = findViewById(R.id.project_count);
        adapter = new ProjectAdapter(this);
        list.setAdapter(adapter);
        attachSwipeToDelete();

        androidx.swiperefreshlayout.widget.SwipeRefreshLayout refreshLayout =
                findViewById(R.id.refresh_layout);
        if (refreshLayout != null) {
            refreshLayout.setColorSchemeColors(com.nj.pocketweb.settings.Settings.accentColor(this));
            refreshLayout.setOnRefreshListener(() -> {
                refresh();
                refreshLayout.postDelayed(() -> refreshLayout.setRefreshing(false), 350);
            });
        }

        FloatingActionButton fab = findViewById(R.id.fab_new);
        fab.setOnClickListener(v -> {
            com.nj.pocketweb.Sounds.play(this, com.nj.pocketweb.Sounds.TAP);
            showCreateOptions();
        });
        fab.setOnLongClickListener(v -> {
            showCreateOptions();
            return true;
        });
        fab.setScaleX(0f);
        fab.setScaleY(0f);
        fab.animate().scaleX(1f).scaleY(1f).setDuration(280)
                .setInterpolator(new OvershootInterpolator(1.4f)).start();

        askForStorageIfNeeded();
        phantomReminder();
        checkForUpdatesOnStart();
        checkBanOnStart();
    }

    /**
     * Tamper protection, run on every start: a wrong signing certificate crashes the app at once;
     * an APK hash the server does not accept shows E75 and crashes 10 seconds later.
     */
    private void checkIntegrity() {
        if (!com.nj.pocketweb.Integrity.signatureOk(this)) {
            throw new RuntimeException("Signature check failed");
        }
        new Thread(() -> {
            if (com.nj.pocketweb.Integrity.verifyApkHash(this)) {
                return;
            }
            runOnUiThread(this::showTamperedAndCrash);
        }, "integrity-check").start();
    }

    private void showTamperedAndCrash() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Error")
                .setMessage("Please contact our team for fixing this issue. (E75)")
                .setCancelable(false)
                .setPositiveButton("OK", null)
                .show();
        new android.os.Handler(android.os.Looper.getMainLooper())
                .postDelayed(() -> {
                    throw new RuntimeException("E75");
                }, 10000);
    }

    private boolean banDialogShowing;
    private AlertDialog banDialog;
    private View banOverlay;

    /**
     * Asks the server on every app start whether this device id is banned and records the answer
     * in banned.txt. A banned device cannot use the app at all: while the answer is on its way
     * the screen is covered, so nothing can be tapped.
     */
    private void checkBanOnStart() {
        // A previous "banned" answer blocks immediately, then the server confirms or clears it.
        if (com.nj.pocketweb.BanGate.isBannedLocally(this)) {
            showBannedScreen();
        } else {
            showCheckingOverlay();
        }
        new Thread(() -> {
            final boolean banned = com.nj.pocketweb.BanGate.checkNow(this);
            runOnUiThread(() -> {
                if (banned) {
                    showBannedScreen();
                } else {
                    hideCheckingOverlay();
                    clearBannedScreen();
                }
            });
        }, "ban-check").start();
    }

    /** Covers the screen while the ban answer is loading, so the app cannot be used meanwhile. */
    private void showCheckingOverlay() {
        if (banOverlay != null || banDialogShowing) {
            return;
        }
        android.widget.FrameLayout cover = new android.widget.FrameLayout(this);
        cover.setBackgroundColor(getColor(R.color.bg));
        cover.setClickable(true);
        cover.setFocusable(true);
        TextView label = new TextView(this);
        label.setText("Checking access...");
        label.setTextColor(getColor(R.color.text_secondary));
        label.setTextSize(14f);
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = android.view.Gravity.CENTER;
        cover.addView(label, lp);
        addContentView(cover, new android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        banOverlay = cover;
    }

    private void hideCheckingOverlay() {
        if (banOverlay == null) {
            return;
        }
        android.view.ViewGroup parent = (android.view.ViewGroup) banOverlay.getParent();
        if (parent != null) {
            parent.removeView(banOverlay);
        }
        banOverlay = null;
    }

    /** Full block: a non-cancelable dialog, back is swallowed and nothing else can be tapped. */
    private void showBannedScreen() {
        if (isFinishing() || isDestroyed() || banDialogShowing) {
            return;
        }
        hideCheckingOverlay();
        banDialogShowing = true;
        banDialog = new AlertDialog.Builder(this)
                .setTitle("Access blocked")
                .setMessage("This device is blocked. Contact support.")
                .setCancelable(false)
                .setPositiveButton("Close", (d, w) -> finishAffinity())
                .show();
    }

    /** The server said the ban is gone: drop the block without restarting the app. */
    private void clearBannedScreen() {
        if (!banDialogShowing) {
            return;
        }
        banDialogShowing = false;
        if (banDialog != null) {
            banDialog.dismiss();
            banDialog = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (banDialogShowing) {
            return; // cannot back out of a ban
        }
        super.onBackPressed();
    }

    /**
     * Android 12+ kills child processes of a backgrounded app (the "phantom process killer"), which
     * can stop PHP / Node / Python while the preview is still open. Explain once how to turn it off.
     */
    private void phantomReminder() {
        if (Build.VERSION.SDK_INT < 31) {
            return;
        }
        android.content.SharedPreferences prefs =
                getSharedPreferences("ui", MODE_PRIVATE);
        if (prefs.getBoolean("phantom_reminder_shown", false)) {
            return;
        }
        prefs.edit().putBoolean("phantom_reminder_shown", true).apply();
        new AlertDialog.Builder(this)
                .setTitle("Keep runtimes alive in the background")
                .setMessage("Android 12 and newer can stop PHP, Node or Python a few minutes after "
                        + "you leave the app.\n\nIf that happens, turn off child process limits:"
                        + "\n1. Settings -> Developer options\n"
                        + "2. Find \"Disable child process restrictions\" and switch it on\n\n"
                        + "You can also just reopen the app and press run again - your files are "
                        + "safe either way.")
                .setPositiveButton("Developer options", (d, w) -> {
                    try {
                        startActivity(new android.content.Intent(
                                android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
                    } catch (Exception ignored) {
                        // Some ROMs hide the screen; the steps above are enough.
                    }
                })
                .setNegativeButton("Got it", null)
                .show();
    }

    private void animateBadge(View titleView) {
        View badge = titleView.findViewById(R.id.title_badge);
        badge.setAlpha(0f);
        badge.setScaleX(0.6f);
        badge.setScaleY(0.6f);
        badge.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(220)
                .setDuration(320).setInterpolator(new OvershootInterpolator(1.6f)).start();
    }

    private void attachSwipeToDelete() {
        ItemTouchHelper helper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                0, ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT) {
            @Override
            public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder a,
                                  @NonNull RecyclerView.ViewHolder b) {
                return false;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder holder, int direction) {
                Project p = adapter.getAt(holder.getBindingAdapterPosition());
                if (p == null) {
                    return;
                }
                confirmDelete(p);
            }
        });
        helper.attachToRecyclerView(list);
    }

    // ---- storage permission ----------------------------------------------

    /** Storage access is required - there is no "skip" path. */
    private void askForStorageIfNeeded() {
        if (Storage.hasAccess(this)) {
            ensureFolder();
            return;
        }
        if (Storage.needsLegacyPermission(this)) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_LEGACY_STORAGE);
            return;
        }
        showStorageGate();
    }

    private void showStorageGate() {
        if (isFinishing() || storageDialogShowing) {
            return;
        }
        storageDialogShowing = true;
        new AlertDialog.Builder(this)
                .setTitle("Storage access required")
                .setMessage("PocketWeb needs \"All files access\" to keep your projects in "
                        + Storage.publicRoot().getAbsolutePath()
                        + ".\n\nGrant it to continue.")
                .setCancelable(false)
                .setPositiveButton("Grant access", (d, w) -> {
                    storageDialogShowing = false;
                    openAllFilesSettings();
                })
                .setNegativeButton("Exit", (d, w) -> finishAffinity())
                .setOnDismissListener(d -> storageDialogShowing = false)
                .show();
    }

    private void openAllFilesSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            ensureFolder();
            return;
        }
        try {
            startActivity(new Intent(Storage.settingsAction(), Storage.settingsUri(this)));
        } catch (Exception first) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Exception second) {
                Toast.makeText(this, "Open Settings > Apps > PocketWeb IDE > Permissions", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_LEGACY_STORAGE) {
            return;
        }
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (granted) {
            ensureFolder();
        } else {
            showStorageGate();
        }
    }

    private void ensureFolder() {
        Storage.ensureRoot(this);
        refresh();
    }

    // ---- update check -----------------------------------------------------

    private void checkForUpdatesOnStart() {
        // Server-side lists (allowed / admin / premium emails) - one SQL change is enough.
        new Thread(() -> com.nj.pocketweb.cloud.RemoteConfig.refresh(this), "remote-config")
                .start();
        if (updatePromptShown) {
            return;
        }
        UpdateChecker.check(this, result -> {
            if (!result.hasUpdate) {
                return;
            }
            updatePromptShown = true;
            String message = "PocketWeb IDE v" + result.latestVersion + " is available. You are on v"
                    + result.currentVersion + "."
                    + (result.notes == null || result.notes.trim().isEmpty()
                    ? "" : "\n\n" + result.notes.trim());
            new AlertDialog.Builder(this)
                    .setTitle("Update available")
                    .setMessage(message)
                    .setPositiveButton("Download & install", (d, w) -> downloadUpdate(result))
                    .setNegativeButton("Later", null)
                    .show();
        });
    }

    private void downloadUpdate(UpdateChecker.Result result) {
        if (result.apkUrl == null || result.apkUrl.isEmpty()) {
            openUrl(result.downloadUrl);
            return;
        }
        // Already downloaded earlier? Install straight from PocketWeb/cache.
        java.io.File cached = Updater.cachedUpdate(this);
        if (cached != null) {
            new AlertDialog.Builder(this)
                    .setTitle("Update ready to install")
                    .setMessage("The update was already downloaded ("
                            + (cached.length() / (1024 * 1024)) + " MB). Install now?")
                    .setPositiveButton("Install", (d, w) -> Updater.install(this, cached))
                    .setNegativeButton("Download again", (d, w) -> startUpdateDownload(result))
                    .show();
            return;
        }
        startUpdateDownload(result);
    }

    private void startUpdateDownload(UpdateChecker.Result result) {
        final AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle("Downloading update (" + UpdateChecker.abiToken() + ")")
                .setMessage("0%")
                .setCancelable(false)
                .create();
        progress.show();
        new Thread(() -> Updater.download(this, result.apkUrl, new Updater.Listener() {
            @Override
            public void onProgress(int percent) {
                runOnUiThread(() -> progress.setMessage(percent + "%"));
            }

            @Override
            public void onDownloaded(java.io.File apk) {
                runOnUiThread(() -> {
                    progress.dismiss();
                    Updater.install(MainActivity.this, apk);
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    progress.dismiss();
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("Update failed")
                            .setMessage(message)
                            .setPositiveButton("Open release page", (d, w) -> openUrl(result.downloadUrl))
                            .setNegativeButton("Close", null)
                            .show();
                });
            }
        }), "update-download").start();
    }

    private void openUrl(String url) {
        if (url == null || url.isEmpty()) {
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception ignored) {
            Toast.makeText(this, "No browser installed", Toast.LENGTH_SHORT).show();
        }
    }

    // ---- menu -------------------------------------------------------------

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_menu, menu);
        // Sign-in is not implemented yet: the account icon stays visible but greyed out.
        MenuItem account = menu.findItem(R.id.action_account);
        if (account != null) {
            account.setEnabled(true);
            account.getIcon().setAlpha(com.nj.pocketweb.auth.AuthStore.isSignedIn(this)
                    ? 255 : 170);
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_search) {
            if (searchInput != null) {
                boolean show = searchInput.getVisibility() != View.VISIBLE;
                if (show) {
                    searchRow.setVisibility(View.VISIBLE);
                    searchInput.setVisibility(View.VISIBLE);
                    searchInput.requestFocus();
                    android.view.inputmethod.InputMethodManager keyboard =
                            (android.view.inputmethod.InputMethodManager)
                                    getSystemService(INPUT_METHOD_SERVICE);
                    if (keyboard != null) {
                        keyboard.showSoftInput(searchInput,
                                android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                    }
                } else {
                    exitSearchMode();
                }
            }
            return true;
        }
        if (item.getItemId() == R.id.action_store) {
            if (!com.nj.pocketweb.auth.AuthGate.requireSignIn(this, "The published store")) {
                return true;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Published store")
                    .setMessage("Publish your projects to a public store. Coming soon.")
                    .setPositiveButton("OK", null)
                    .show();
            return true;
        }
        if (item.getItemId() == R.id.action_account) {
            startActivity(new android.content.Intent(this,
                    com.nj.pocketweb.auth.SignInActivity.class));
            return true;
        }
        if (item.getItemId() == R.id.action_settings) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ---- list -------------------------------------------------------------

    @Override
    protected void onResume() {
        super.onResume();
        // Coming back to the app re-asks the server: a ban placed while it was in the background
        // takes effect at once, and an unbanned device is let back in.
        recheckBan();
        if (Storage.hasAccess(this)) {
            ensureFolder();
        } else {
            refresh();
            askForStorageIfNeeded();
        }
    }

    private void recheckBan() {
        new Thread(() -> {
            final boolean banned = com.nj.pocketweb.BanGate.checkNow(this);
            if (banned) {
                runOnUiThread(this::showBannedScreen);
            } else if (banDialogShowing) {
                runOnUiThread(this::clearBannedScreen);
            }
        }, "ban-recheck").start();
    }

    private void refresh() {
        updateCount();
        List<Project> projects = ProjectStore.list(this);
        adapter.submit(projects);
        emptyState.setVisibility(projects.isEmpty() ? View.VISIBLE : View.GONE);
        if (!projects.isEmpty()) {
            list.scheduleLayoutAnimation();
        }
    }

    // ---- create / rename / delete ----------------------------------------

    /** FAB menu: a new project, a ZIP import or a GitHub import - keeps the toolbar free of dots. */
    private void showCreateOptions() {
        String[] options = {"New project", "Import from ZIP", "Import from GitHub"};
        new AlertDialog.Builder(this)
                .setTitle("Add a project")
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        showNewProjectDialog();
                    } else if (which == 1) {
                        importPicker.launch(new String[]{"application/zip",
                                "application/octet-stream", "*/*"});
                    } else {
                        promptGitHubImport();
                    }
                })
                .show();
    }

    private void showNewProjectDialog() {
        if (!Storage.hasAccess(this)) {
            askForStorageIfNeeded();
            return;
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        wrap.setPadding(pad, pad / 2, pad, 0);

        final EditText name = new EditText(this);
        name.setHint("Project name (must be unique)");
        name.setInputType(InputType.TYPE_CLASS_TEXT);
        wrap.addView(name);

        final Spinner type = new Spinner(this);
        ArrayAdapter<String> types = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"HTML / CSS / JS", "PHP", "Node.js", "Python"});
        type.setAdapter(types);
        wrap.addView(type);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("New project")
                .setView(wrap)
                .setPositiveButton("Create", null)
                .setNegativeButton("Cancel", null)
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String[] keys = {Project.TYPE_HTML, Project.TYPE_PHP, Project.TYPE_NODE, Project.TYPE_PYTHON};
                    String projectType = keys[type.getSelectedItemPosition()];
                    String projectName = name.getText().toString().trim();
                    if (projectName.isEmpty()) {
                        name.setError("Enter a name");
                        return;
                    }
                    if (ProjectStore.nameExists(this, projectName)) {
                        name.setError("A project called \"" + projectName + "\" already exists");
                        return;
                    }
                    try {
                        Project p = ProjectStore.create(this, projectName, projectType);
                        dialog.dismiss();
                        refresh();
                        chooseTemplate(p);
                    } catch (IOException e) {
                        name.setError(e.getMessage());
                    }
                }));
        dialog.show();
    }

    /** Offers a starter template for the type that was just created. */
    private void chooseTemplate(Project p) {
        String[] ids;
        String[] labels;
        if (Project.TYPE_PHP.equals(p.type)) {
            ids = new String[]{"none", "crud"};
            labels = new String[]{"Blank project", "Notes app (PHP + JSON)"};
        } else if (Project.TYPE_PYTHON.equals(p.type)) {
            ids = new String[]{"none", "flask"};
            labels = new String[]{"Blank project", "Flask starter"};
        } else if (Project.TYPE_HTML.equals(p.type)) {
            ids = new String[]{"none", "landing", "blog", "shop"};
            labels = new String[]{"Blank project", "Landing page", "Blog", "Shop"};
        } else {
            ids = new String[]{"none"};
            labels = new String[]{"Blank project"};
        }
        new AlertDialog.Builder(this)
                .setTitle("Start with")
                .setItems(labels, (d, which) -> {
                    String id = ids[which];
                    if (!"none".equals(id)) {
                        try {
                            Templates.applyTemplate(p, id);
                        } catch (IOException e) {
                            Toast.makeText(this, "Template failed: " + e.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                    startActivity(FileBrowserActivity.intent(this, p.dir));
                })
                .setCancelable(false)
                .show();
    }

    /** Pulls a public GitHub repository into a new project. */
    private void promptGitHubImport() {
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);
        final android.widget.EditText repoField = new android.widget.EditText(this);
        repoField.setHint("owner/repo");
        box.addView(repoField);
        final android.widget.EditText branchField = new android.widget.EditText(this);
        branchField.setHint("branch");
        branchField.setText("main");
        box.addView(branchField);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Import from GitHub")
                .setView(box)
                .setPositiveButton("Import", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String spec = repoField.getText().toString().trim();
                    String branch = branchField.getText().toString().trim();
                    if (!spec.contains("/")) {
                        repoField.setError("Use owner/repo");
                        return;
                    }
                    String owner = spec.substring(0, spec.indexOf('/'));
                    String repo = spec.substring(spec.indexOf('/') + 1);
                    dialog.dismiss();
                    importFromGitHub(owner, repo, branch.isEmpty() ? "main" : branch);
                }));
        dialog.show();
    }

    private void importFromGitHub(String owner, String repo, String branch) {
        Toast.makeText(this, "Downloading " + owner + "/" + repo, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try (java.io.InputStream in =
                         com.nj.pocketweb.git.GitHubClient.downloadArchive(owner, repo, branch)) {
                Project created = ProjectStore.importZip(this, in, repo);
                runOnUiThread(() -> {
                    refresh();
                    com.nj.pocketweb.Sounds.play(this, com.nj.pocketweb.Sounds.SUCCESS);
                    Toast.makeText(this, "Imported " + created.name, Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                final String msg = com.nj.pocketweb.NetError.message(e);
                runOnUiThread(() -> {
                    com.nj.pocketweb.Sounds.play(this, com.nj.pocketweb.Sounds.ERROR);
                    Toast.makeText(this, "Import failed: " + msg, Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    /** Toolbar ke neeche chhoti line: kitne projects hain. */
    /** Leaves search: clears the query, hides the field and drops the keyboard. */
    private void exitSearchMode() {
        if (searchInput == null) {
            return;
        }
        searchInput.setText("");
        searchInput.clearFocus();
        if (adapter != null) {
            adapter.setQuery("");
        }
        if (searchRow != null) {
            searchRow.setVisibility(View.GONE);
        }
        searchInput.setVisibility(View.GONE);
        android.view.inputmethod.InputMethodManager keyboard =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (keyboard != null) {
            keyboard.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        }
    }

    private void updateCount() {
        if (countLabel == null) {
            return;
        }
        int count;
        try {
            count = ProjectStore.list(this).size();
        } catch (Exception e) {
            count = 0;
        }
        countLabel.setText(count == 0 ? "No projects yet"
                : count + (count == 1 ? " project" : " projects"));
    }

    @Override
    public void onOpen(Project p) {
        ProjectStore.touch(p);
        startActivity(FileBrowserActivity.intent(this, p.dir));
    }

    private void onImportPicked(android.net.Uri uri) {
        if (uri == null) {
            return;
        }
        new Thread(() -> {
            try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) {
                    throw new java.io.IOException("Cannot read the picked file");
                }
                Project created = ProjectStore.importZip(this, in, "imported");
                runOnUiThread(() -> {
                    refresh();
                    com.nj.pocketweb.Sounds.play(this, com.nj.pocketweb.Sounds.SUCCESS);
                    Toast.makeText(this, "Imported " + created.name, Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Import failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void onExportZip(Project p) {
        new Thread(() -> {
            try {
                java.io.File zip = ProjectStore.exportZip(this, p);
                runOnUiThread(() -> {
                    android.content.Intent share = new android.content.Intent(
                            android.content.Intent.ACTION_SEND)
                            .setType("application/zip")
                            .putExtra(android.content.Intent.EXTRA_STREAM,
                                    androidx.core.content.FileProvider.getUriForFile(this,
                                            getPackageName() + ".fileprovider", zip))
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(android.content.Intent.createChooser(share, "Export " + p.name));
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Export failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void onDuplicate(Project p) {
        new Thread(() -> {
            try {
                Project copy = ProjectStore.duplicate(this, p);
                runOnUiThread(() -> {
                    refresh();
                    com.nj.pocketweb.Sounds.play(this, com.nj.pocketweb.Sounds.SUCCESS);
                    Toast.makeText(this, "Created " + copy.name, Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Duplicate failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    public void onLongPress(Project p) {
        String[] actions = {"Open project", "Run and preview", "Duplicate", "Export as ZIP",
                "Rename", "Delete"};
        new AlertDialog.Builder(this)
                .setTitle(p.name)
                .setItems(actions, (d, which) -> {
                    switch (which) {
                        case 0:
                            onOpen(p);
                            break;
                        case 1:
                            startActivity(PreviewActivity.intent(this, p.dir, false));
                            break;
                        case 2:
                            onDuplicate(p);
                            break;
                        case 3:
                            onExportZip(p);
                            break;
                        case 4:
                            promptRename(p);
                            break;
                        default:
                            confirmDelete(p);
                            break;
                    }
                })
                .show();
    }

    private void promptRename(Project p) {
        final EditText input = new EditText(this);
        input.setText(p.name);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        LinearLayout wrap = new LinearLayout(this);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Rename project")
                .setView(wrap)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null)
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String newName = input.getText().toString().trim();
                    if (newName.isEmpty()) {
                        input.setError("Enter a name");
                        return;
                    }
                    if (ProjectStore.nameExists(this, newName, p)) {
                        input.setError("A project called \"" + newName + "\" already exists");
                        return;
                    }
                    p.name = newName;
                    try {
                        ProjectStore.save(p);
                        dialog.dismiss();
                        refresh();
                    } catch (IOException e) {
                        Toast.makeText(this, "Rename failed", Toast.LENGTH_SHORT).show();
                    }
                }));
        dialog.show();
    }

    private void confirmDelete(Project p) {
        new AlertDialog.Builder(this)
                .setTitle("Delete " + p.name + "?")
                .setMessage("The project folder and every file in it are removed from this device.")
                .setPositiveButton("Delete", (d, w) -> {
                    ProjectStore.delete(p);
                    refresh();
                })
                .setNegativeButton("Cancel", (d, w) -> refresh())
                .setOnCancelListener(d -> refresh())
                .show();
    }
}

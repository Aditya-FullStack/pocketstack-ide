package com.pocketstack.ide;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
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
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.floatingactionbutton.FloatingActionButton;

import java.io.IOException;
import java.util.List;

/** Project list. First launch asks for storage access and creates /sdcard/PocketStack. */
public class MainActivity extends AppCompatActivity implements ProjectAdapter.Listener {

    private static final int REQ_LEGACY_STORAGE = 41;

    private ProjectAdapter adapter;
    private TextView emptyState;
    private Toolbar toolbar;
    private boolean askedForStorage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        emptyState = findViewById(R.id.empty_state);

        RecyclerView list = findViewById(R.id.project_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ProjectAdapter(this);
        list.setAdapter(adapter);

        FloatingActionButton fab = findViewById(R.id.fab_new);
        fab.setOnClickListener(v -> showNewProjectDialog());

        askForStorageIfNeeded();
    }

    // ---- storage permission ----------------------------------------------

    private void askForStorageIfNeeded() {
        if (Storage.hasAccess(this)) {
            ensureFolder();
            return;
        }
        if (Storage.needsLegacyPermission(this)) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_LEGACY_STORAGE);
            return;
        }
        if (askedForStorage) {
            ensureFolder();
            return;
        }
        askedForStorage = true;
        new AlertDialog.Builder(this)
                .setTitle("Storage access")
                .setMessage("PocketStack keeps your projects in a plain folder:\n\n"
                        + Storage.publicRoot().getAbsolutePath()
                        + "\n\nGrant \"All files access\" so the folder is visible in any file manager "
                        + "and exportable. Without it the app still works, but projects stay inside "
                        + "Android/data/" + getPackageName() + "/files/" + Storage.FOLDER + ".")
                .setPositiveButton("Grant access", (d, w) -> openAllFilesSettings())
                .setNegativeButton("Not now", (d, w) -> ensureFolder())
                .show();
    }

    private void openAllFilesSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            ensureFolder();
            return;
        }
        try {
            Intent intent = new Intent(Storage.settingsAction(), Storage.settingsUri(this));
            startActivity(intent);
        } catch (Exception first) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Exception second) {
                Toast.makeText(this, "Open Settings > Apps > PocketStack > Permissions", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LEGACY_STORAGE) {
            ensureFolder();
        }
    }

    private void ensureFolder() {
        java.io.File root = Storage.ensureRoot(this);
        if (toolbar != null) {
            toolbar.setSubtitle(root.getAbsolutePath());
        }
        refresh();
    }

    // ---- list -------------------------------------------------------------

    @Override
    protected void onResume() {
        super.onResume();
        if (Storage.hasAccess(this)) {
            ensureFolder();
        } else {
            refresh();
        }
    }

    private void refresh() {
        List<Project> projects = ProjectStore.list(this);
        adapter.submit(projects);
        emptyState.setVisibility(projects.isEmpty() ? View.VISIBLE : View.GONE);
    }

    // ---- create / rename / delete ----------------------------------------

    private void showNewProjectDialog() {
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
                        startActivity(EditorActivity.intent(this, p.dir));
                    } catch (IOException e) {
                        name.setError(e.getMessage());
                    }
                }));
        dialog.show();
    }

    @Override
    public void onOpen(Project p) {
        startActivity(EditorActivity.intent(this, p.dir));
    }

    @Override
    public void onLongPress(Project p) {
        String[] actions = {"Open editor", "Run and preview", "Rename", "Delete"};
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
                .setNegativeButton("Cancel", null)
                .show();
    }
}

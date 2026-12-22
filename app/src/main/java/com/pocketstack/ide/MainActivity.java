package com.pocketstack.ide;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.floatingactionbutton.FloatingActionButton;

import java.io.IOException;
import java.util.List;

/** Project list: create, open, rename, delete. */
public class MainActivity extends AppCompatActivity implements ProjectAdapter.Listener {

    private ProjectAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        RecyclerView list = findViewById(R.id.project_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ProjectAdapter(this);
        list.setAdapter(adapter);

        FloatingActionButton fab = findViewById(R.id.fab_new);
        fab.setOnClickListener(v -> showNewProjectDialog());
    }

    @Override
    protected void onResume() {
        super.onResume();
        List<Project> projects = ProjectStore.list(this);
        adapter.submit(projects);
        if (projects.isEmpty()) {
            Toast.makeText(this, "No projects yet - tap + to create one", Toast.LENGTH_LONG).show();
        }
    }

    private void showNewProjectDialog() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        wrap.setPadding(pad, pad / 2, pad, 0);

        EditText name = new EditText(this);
        name.setHint("Project name");
        name.setInputType(InputType.TYPE_CLASS_TEXT);
        wrap.addView(name);

        Spinner type = new Spinner(this);
        ArrayAdapter<String> types = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"HTML / CSS / JS", "PHP", "Node.js", "Python"});
        type.setAdapter(types);
        wrap.addView(type);

        new AlertDialog.Builder(this)
                .setTitle("New project")
                .setView(wrap)
                .setPositiveButton("Create", (d, w) -> {
                    String[] keys = {Project.TYPE_HTML, Project.TYPE_PHP, Project.TYPE_NODE, Project.TYPE_PYTHON};
                    String projectType = keys[type.getSelectedItemPosition()];
                    String projectName = name.getText().toString().trim();
                    if (projectName.isEmpty()) {
                        projectName = "untitled";
                    }
                    try {
                        Project p = ProjectStore.create(this, projectName, projectType);
                        startActivity(EditorActivity.intent(this, p.dir));
                    } catch (IOException e) {
                        Toast.makeText(this, "Create failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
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
        EditText input = new EditText(this);
        input.setText(p.name);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        LinearLayout wrap = new LinearLayout(this);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("Rename project")
                .setView(wrap)
                .setPositiveButton("Save", (d, w) -> {
                    p.name = input.getText().toString().trim();
                    try {
                        ProjectStore.save(p);
                        onResume();
                    } catch (IOException e) {
                        Toast.makeText(this, "Rename failed", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmDelete(Project p) {
        new AlertDialog.Builder(this)
                .setTitle("Delete " + p.name + "?")
                .setMessage("The project folder and every file in it are removed from this device.")
                .setPositiveButton("Delete", (d, w) -> {
                    ProjectStore.delete(p);
                    onResume();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}

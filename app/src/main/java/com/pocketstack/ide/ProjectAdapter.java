package com.pocketstack.ide;

import com.pocketstack.ide.R;
import com.pocketstack.ide.project.Project;

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

public class ProjectAdapter extends RecyclerView.Adapter<ProjectAdapter.VH> {

    public interface Listener {
        void onOpen(Project p);

        void onLongPress(Project p);
    }

    private final List<Project> all = new ArrayList<>();
    private final List<Project> items = new ArrayList<>();
    private String query = "";
    private final Listener listener;

    public ProjectAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submit(List<Project> projects) {
        all.clear();
        all.addAll(projects);
        all.sort((a, b) -> {
            if (a.lastOpened != b.lastOpened) {
                return Long.compare(b.lastOpened, a.lastOpened);
            }
            return a.name.compareToIgnoreCase(b.name);
        });
        applyFilter();
    }

    public void setQuery(String text) {
        query = text == null ? "" : text.trim().toLowerCase(java.util.Locale.US);
        applyFilter();
    }

    private void applyFilter() {
        items.clear();
        for (Project p : all) {
            if (query.isEmpty() || p.name.toLowerCase(java.util.Locale.US).contains(query)) {
                items.add(p);
            }
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_project, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Project p = items.get(position);
        holder.name.setText(p.name);
        holder.meta.setText(p.entryFile + "   -   " + portLabel(p));
        holder.badge.setText(badgeFor(p.type));
        holder.badge.setTextColor(colorFor(p.type));
        holder.itemView.setOnClickListener(v -> listener.onOpen(p));
        holder.itemView.setOnLongClickListener(v -> {
            listener.onLongPress(p);
            return true;
        });
    }

    private static String portLabel(Project p) {
        if (Project.TYPE_NODE.equals(p.type) || Project.TYPE_PYTHON.equals(p.type)) {
            return "port " + p.port;
        }
        return Project.TYPE_PHP.equals(p.type) ? "Apache + php-fpm" : "static site";
    }

    private static String badgeFor(String type) {
        switch (type) {
            case Project.TYPE_PHP:
                return "PHP";
            case Project.TYPE_NODE:
                return "NODE";
            case Project.TYPE_PYTHON:
                return "PY";
            default:
                return "WEB";
        }
    }

    private static int colorFor(String type) {
        switch (type) {
            case Project.TYPE_PHP:
                return Color.parseColor("#8B9DFF");
            case Project.TYPE_NODE:
                return Color.parseColor("#7CE38B");
            case Project.TYPE_PYTHON:
                return Color.parseColor("#FFD166");
            default:
                return Color.parseColor("#8FD3FF");
        }
    }

    public Project getAt(int position) {
        if (position < 0 || position >= items.size()) {
            return null;
        }
        return items.get(position);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView meta;
        final TextView badge;

        VH(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.project_name);
            meta = itemView.findViewById(R.id.project_meta);
            badge = itemView.findViewById(R.id.project_badge);
        }
    }
}

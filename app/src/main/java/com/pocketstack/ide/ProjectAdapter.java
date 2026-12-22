package com.pocketstack.ide;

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

    private final List<Project> items = new ArrayList<>();
    private final Listener listener;

    public ProjectAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submit(List<Project> projects) {
        items.clear();
        items.addAll(projects);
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
        holder.meta.setText(p.type.toUpperCase() + "  -  " + p.entryFile + "  -  port " + p.port);
        holder.itemView.setOnClickListener(v -> listener.onOpen(p));
        holder.itemView.setOnLongClickListener(v -> {
            listener.onLongPress(p);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView meta;

        VH(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.project_name);
            meta = itemView.findViewById(R.id.project_meta);
        }
    }
}

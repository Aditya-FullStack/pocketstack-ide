package com.nj.pocketweb.files;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.nj.pocketweb.R;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class FileAdapter extends RecyclerView.Adapter<FileAdapter.VH> {

    public interface Listener {
        void onOpen(FileEntry entry);

        void onLongPress(FileEntry entry);
    }

    private static final SimpleDateFormat STAMP =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

    private final List<FileEntry> items = new ArrayList<>();
    private final Listener listener;

    public FileAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submit(List<FileEntry> entries) {
        items.clear();
        items.addAll(entries);
        notifyDataSetChanged();
    }

    public FileEntry getAt(int position) {
        return position >= 0 && position < items.size() ? items.get(position) : null;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_file, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        FileEntry entry = items.get(position);
        holder.name.setText(entry.name);
        holder.meta.setText(STAMP.format(new Date(entry.modified))
                + (entry.directory ? "" : "   \u00B7   " + humanSize(entry.size)));
        holder.icon.setImageResource(entry.directory ? R.drawable.ic_folder : R.drawable.ic_file);
        android.content.Context ctx = holder.itemView.getContext();
        holder.icon.setColorFilter(entry.directory
                ? com.nj.pocketweb.settings.Settings.accentColor(ctx)
                : ctx.getColor(R.color.text_secondary));
        holder.itemView.setOnClickListener(v -> listener.onOpen(entry));
        holder.itemView.setOnLongClickListener(v -> {
            listener.onLongPress(entry);
            return true;
        });
    }

    private static String humanSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024f);
        }
        return String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView meta;
        final ImageView icon;

        VH(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.file_name);
            meta = itemView.findViewById(R.id.file_meta);
            icon = itemView.findViewById(R.id.file_icon);
        }
    }
}

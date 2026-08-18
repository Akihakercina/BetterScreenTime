package com.example.betterscreentime;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.util.List;
import java.util.Set;

public class AppListAdapter extends RecyclerView.Adapter<AppListAdapter.VH> {
    public interface OnCheckedChange {
        void onChecked(String packageName, boolean checked);
    }
    public interface OnUnblockRequested {
        void onUnblockRequested(String packageName);
    }

    private final List<AppInfo> apps;
    private final Set<String> checkedSet;
    private final OnCheckedChange listener;
    private final OnUnblockRequested unblockListener;

    public AppListAdapter(List<AppInfo> apps, Set<String> checkedSet, OnCheckedChange listener, OnUnblockRequested unblockListener) {
        this.apps = apps;
        this.checkedSet = checkedSet;
        this.listener = listener;
        this.unblockListener = unblockListener;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_app_checkbox, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        AppInfo app = apps.get(position);
        holder.label.setText(app.label);
        holder.icon.setImageDrawable(app.icon);
        holder.checkbox.setOnCheckedChangeListener(null);
        boolean checked = checkedSet.contains(app.packageName);
        holder.checkbox.setChecked(checked);
        holder.checkbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                // Checking the box = blocking the app. No challenge needed.
                listener.onChecked(app.packageName, true);
                return;
            }

            // Unchecking = trying to unblock. Revert immediately and gate
            // the real change behind the panel challenge.
            buttonView.setOnCheckedChangeListener(null);
            buttonView.setChecked(true);
            onBindViewHolder(holder, position); // re-wires checkbox + click listeners cleanly

            unblockListener.onUnblockRequested(app.packageName);
        });
        holder.itemView.setOnClickListener(v -> {
            boolean newState = !holder.checkbox.isChecked();
            holder.checkbox.setChecked(newState);
            listener.onChecked(app.packageName, newState);
        });
    }

    @Override
    public int getItemCount() {
        return apps.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        ImageView icon;
        TextView label;
        CheckBox checkbox;
        VH(@NonNull View itemView) {
            super(itemView);
            icon = itemView.findViewById(R.id.icon);
            label = itemView.findViewById(R.id.label);
            checkbox = itemView.findViewById(R.id.checkbox);
        }
    }
}

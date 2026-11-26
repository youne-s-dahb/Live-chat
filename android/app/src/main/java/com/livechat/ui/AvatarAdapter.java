package com.livechat.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.livechat.R;

import java.util.List;

public class AvatarAdapter extends RecyclerView.Adapter<AvatarAdapter.ViewHolder> {
    public interface OnAvatarSelectedListener {
        void onAvatarSelected(int resId);
    }

    private final List<Integer> avatars;
    private final OnAvatarSelectedListener listener;
    private int selected = 0;

    public AvatarAdapter(List<Integer> avatars, OnAvatarSelectedListener listener) {
        this.avatars = avatars;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_avatar, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        int resId = avatars.get(position);
        holder.image.setImageResource(resId);
        holder.image.setBackgroundResource(position == selected ? R.drawable.avatar_selection : 0);
        holder.itemView.setOnClickListener(v -> {
            int previous = selected;
            selected = holder.getBindingAdapterPosition();
            notifyItemChanged(previous);
            notifyItemChanged(selected);
            listener.onAvatarSelected(resId);
        });
    }

    @Override
    public int getItemCount() { return avatars.size(); }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView image;
        ViewHolder(@NonNull View itemView) {
            super(itemView);
            image = itemView.findViewById(R.id.avatarImage);
            image.setClipToOutline(true);
            image.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            });
        }
    }
}

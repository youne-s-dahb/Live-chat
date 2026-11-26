package com.livechat.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.livechat.R;
import com.livechat.model.ChatMessage;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MessageAdapter extends RecyclerView.Adapter<MessageAdapter.ViewHolder> {
    public interface Listener {
        void onOpenImage(File image);
        void onOpenFile(File file, String mimeType);
        void onPlaybackError(String message);
    }

    private final List<ChatMessage> messages;
    private final Listener listener;
    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private MediaPlayer activePlayer;
    private ChatMessage activeMessage;
    private boolean preparing;
    private final Runnable progressUpdater = new Runnable() {
        @Override
        public void run() {
            if (activePlayer == null || activeMessage == null || preparing
                    || !activePlayer.isPlaying()) return;
            int index = messages.indexOf(activeMessage);
            if (index >= 0) notifyItemChanged(index);
            mainHandler.postDelayed(this, 300);
        }
    };

    public MessageAdapter(List<ChatMessage> messages, Listener listener) {
        this.messages = messages;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_message, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        ChatMessage message = messages.get(position);
        boolean sent = message.isSentByMe();
        holder.row.setGravity(sent ? Gravity.END : Gravity.START);
        holder.sender.setText(message.getSender());
        holder.sender.setVisibility(message.getSender().isEmpty()
                ? View.GONE : View.VISIBLE);
        holder.sender.setGravity(sent ? Gravity.END : Gravity.START);

        if (message.isText()) {
            holder.text.setVisibility(View.VISIBLE);
            holder.text.setText(message.getText());
            holder.text.setTextAlignment(sent
                    ? View.TEXT_ALIGNMENT_TEXT_END : View.TEXT_ALIGNMENT_TEXT_START);
            holder.text.setBackgroundResource(sent
                    ? R.drawable.message_sent : R.drawable.message_received);
            holder.text.setTypeface(null, Typeface.NORMAL);
            holder.media.setVisibility(View.GONE);
            holder.image.setOnClickListener(null);
            holder.fileInfo.setOnClickListener(null);
            return;
        }

        holder.text.setVisibility(View.GONE);
        holder.media.setVisibility(View.VISIBLE);
        holder.media.setBackgroundResource(sent
                ? R.drawable.media_sent : R.drawable.media_received);
        holder.transferStatus.setTextColor(0xFFE0E2EA);
        holder.image.setVisibility(View.GONE);
        holder.fileInfo.setVisibility(View.GONE);
        holder.audioInfo.setVisibility(View.GONE);
        holder.transferProgress.setVisibility(View.GONE);
        holder.transferStatus.setText(message.getStatus());

        String kind = message.getMediaKind();
        if ("IMAGE".equals(kind)) {
            bindImage(holder, message);
        } else if ("VOICE".equals(kind) || "AUDIO".equals(kind)) {
            bindAudio(holder, message);
        } else {
            bindFile(holder, message);
        }
        bindTransferStatus(holder, message);
    }

    private void bindImage(ViewHolder holder, ChatMessage message) {
        holder.image.setVisibility(View.VISIBLE);
        holder.image.setImageDrawable(null);
        holder.image.setOnClickListener(null);
        holder.image.setTag(null);
        String path = message.getLocalPath();
        if (path == null) return;
        holder.image.setTag(path);
        holder.image.setOnClickListener(view -> {
            File file = new File(path);
            if (file.isFile()) listener.onOpenImage(file);
            else listener.onPlaybackError("L'image n'est pas disponible.");
        });
        imageExecutor.execute(() -> {
            Bitmap bitmap = decodePreview(path);
            if (bitmap == null) return;
            mainHandler.post(() -> {
                if (path.equals(holder.image.getTag())) holder.image.setImageBitmap(bitmap);
            });
        });
    }

    private Bitmap decodePreview(String path) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 480, 360);
        return BitmapFactory.decodeFile(path, options);
    }

    private int sampleSize(int width, int height, int requestedWidth, int requestedHeight) {
        int sample = 1;
        while (width / (sample * 2) > requestedWidth
                || height / (sample * 2) > requestedHeight) sample *= 2;
        return sample;
    }

    private void bindFile(ViewHolder holder, ChatMessage message) {
        holder.fileInfo.setVisibility(View.VISIBLE);
        holder.fileName.setText(message.getFileName());
        holder.fileName.setTextColor(0xFFFFFFFF);
        String detail = formatSize(message.getSize());
        if (!message.getStatus().isEmpty()) detail += " · " + message.getStatus();
        holder.fileDetails.setText(detail);
        holder.fileDetails.setTextColor(0xFFE0E2EA);
        holder.fileIcon.setText(iconFor(message.getFileName()));
        holder.fileInfo.setOnClickListener(view -> {
            String path = message.getLocalPath();
            if (path == null) return;
            File file = new File(path);
            if (file.isFile()) listener.onOpenFile(file, message.getMimeType());
            else listener.onPlaybackError("Le fichier n'est pas disponible.");
        });
    }

    private void bindAudio(ViewHolder holder, ChatMessage message) {
        holder.audioInfo.setVisibility(View.VISIBLE);
        holder.audioFileName.setText(message.getFileName());
        holder.audioFileName.setTextColor(0xFFFFFFFF);
        boolean active = activeMessage == message;
        holder.audioPlayButton.setText(active && activePlayer != null
                && activePlayer.isPlaying() ? "Ⅱ" : "▶");
        long length = message.getDurationMillis();
        int progress = 0;
        if (active && activePlayer != null && !preparing) {
            int duration = activePlayer.getDuration();
            int position = activePlayer.getCurrentPosition();
            if (duration > 0) {
                progress = position * 1000 / duration;
                length = duration;
            }
        }
        holder.audioProgress.setProgress(progress);
        holder.audioDuration.setText(formatDuration(length));
        holder.audioDuration.setTextColor(0xFFE0E2EA);
        holder.audioPlayButton.setOnClickListener(view -> togglePlayback(message));
    }

    private void bindTransferStatus(ViewHolder holder, ChatMessage message) {
        if (message.getProgress() < 100
                && (message.getStatus().contains("…")
                || message.getStatus().toLowerCase(Locale.ROOT).contains("envoi")
                || message.getStatus().toLowerCase(Locale.ROOT).contains("télécharg"))) {
            holder.transferProgress.setVisibility(View.VISIBLE);
            holder.transferProgress.setProgress(message.getProgress());
        }
    }

    private void togglePlayback(ChatMessage message) {
        String path = message.getLocalPath();
        if (path == null || !new File(path).isFile()) {
            listener.onPlaybackError("Le fichier audio n'est pas encore disponible.");
            return;
        }
        if (activeMessage == message && activePlayer != null && !preparing) {
            if (activePlayer.isPlaying()) activePlayer.pause();
            else activePlayer.start();
            notifyItemChanged(messages.indexOf(message));
            if (activePlayer.isPlaying()) mainHandler.post(progressUpdater);
            return;
        }

        releasePlayer();
        activeMessage = message;
        preparing = true;
        activePlayer = new MediaPlayer();
        try {
            activePlayer.setDataSource(path);
            activePlayer.setOnPreparedListener(player -> {
                if (activePlayer != player) {
                    player.release();
                    return;
                }
                preparing = false;
                player.start();
                mainHandler.post(progressUpdater);
                notifyItemChanged(messages.indexOf(message));
            });
            activePlayer.setOnCompletionListener(player -> {
                releasePlayer();
                notifyItemChanged(messages.indexOf(message));
            });
            activePlayer.setOnErrorListener((player, what, extra) -> {
                releasePlayer();
                listener.onPlaybackError("Impossible de lire ce fichier audio.");
                notifyItemChanged(messages.indexOf(message));
                return true;
            });
            activePlayer.prepareAsync();
        } catch (IOException | IllegalStateException exception) {
            releasePlayer();
            listener.onPlaybackError("Impossible de lire ce fichier audio.");
        }
    }

    private void releasePlayer() {
        mainHandler.removeCallbacks(progressUpdater);
        MediaPlayer player = activePlayer;
        activePlayer = null;
        activeMessage = null;
        preparing = false;
        if (player != null) {
            try {
                player.stop();
            } catch (IllegalStateException ignored) {
            }
            player.release();
        }
    }

    private String iconFor(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".pdf")) return "PDF";
        if (lower.endsWith(".zip") || lower.endsWith(".rar")) return "ZIP";
        return "FILE";
    }

    private String formatSize(long size) {
        if (size < 1024) return size + " B";
        if (size < 1024 * 1024) return String.format(Locale.getDefault(), "%.1f KB", size / 1024.0);
        return String.format(Locale.getDefault(), "%.1f MB", size / (1024.0 * 1024.0));
    }

    private String formatDuration(long millis) {
        long seconds = millis / 1000;
        return (seconds / 60) + ":" + String.format(Locale.getDefault(), "%02d", seconds % 60);
    }

    public void release() {
        releasePlayer();
        imageExecutor.shutdownNow();
    }

    @Override
    public int getItemCount() {
        return messages.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final LinearLayout row;
        final TextView sender;
        final TextView text;
        final LinearLayout media;
        final ImageView image;
        final LinearLayout fileInfo;
        final TextView fileIcon;
        final TextView fileName;
        final TextView fileDetails;
        final LinearLayout audioInfo;
        final Button audioPlayButton;
        final TextView audioFileName;
        final ProgressBar audioProgress;
        final TextView audioDuration;
        final ProgressBar transferProgress;
        final TextView transferStatus;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            row = itemView.findViewById(R.id.messageRow);
            sender = itemView.findViewById(R.id.senderName);
            text = itemView.findViewById(R.id.messageText);
            media = itemView.findViewById(R.id.mediaContainer);
            image = itemView.findViewById(R.id.mediaImage);
            fileInfo = itemView.findViewById(R.id.fileInfo);
            fileIcon = itemView.findViewById(R.id.fileIcon);
            fileName = itemView.findViewById(R.id.fileName);
            fileDetails = itemView.findViewById(R.id.fileDetails);
            audioInfo = itemView.findViewById(R.id.audioInfo);
            audioPlayButton = itemView.findViewById(R.id.audioPlayButton);
            audioFileName = itemView.findViewById(R.id.audioFileName);
            audioProgress = itemView.findViewById(R.id.audioProgress);
            audioDuration = itemView.findViewById(R.id.audioDuration);
            transferProgress = itemView.findViewById(R.id.transferProgress);
            transferStatus = itemView.findViewById(R.id.transferStatus);
        }
    }
}

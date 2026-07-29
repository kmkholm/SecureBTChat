package com.drtawfik.securebtchat;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaPlayer;
import android.util.LruCache;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MessageAdapter extends RecyclerView.Adapter<MessageAdapter.Holder> {

    public interface OnMessageClick {
        void onClick(ChatMessage m);
    }

    private static final LruCache<String, Bitmap> THUMBS = new LruCache<String, Bitmap>(24) {
    };

    private final List<ChatMessage> messages = new ArrayList<>();
    private final OnMessageClick onClick;
    private final OnMessageClick onLongClick;

    private MediaPlayer player;
    private String playingPath;

    public MessageAdapter(OnMessageClick onClick, OnMessageClick onLongClick) {
        this.onClick = onClick;
        this.onLongClick = onLongClick;
    }

    @SuppressLint("NotifyDataSetChanged")
    public void stopPlayback() {
        if (player != null) {
            try {
                player.stop();
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
        playingPath = null;
        notifyDataSetChanged();
    }

    @SuppressLint("NotifyDataSetChanged")
    private void togglePlay(ChatMessage m) {
        if (m.filePath == null) return;
        boolean wasPlaying = m.filePath.equals(playingPath);
        stopPlayback();
        if (wasPlaying) return;
        try {
            player = new MediaPlayer();
            player.setDataSource(m.filePath);
            player.prepare();
            player.setOnCompletionListener(mp -> stopPlayback());
            player.start();
            playingPath = m.filePath;
            notifyDataSetChanged();
        } catch (Exception e) {
            stopPlayback();
        }
    }

    public void add(ChatMessage m) {
        messages.add(m);
        notifyItemInserted(messages.size() - 1);
    }

    @SuppressLint("NotifyDataSetChanged")
    public void setAll(List<ChatMessage> all) {
        messages.clear();
        messages.addAll(all);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_message, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        ChatMessage m = messages.get(position);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) h.bubble.getLayoutParams();

        h.image.setVisibility(View.GONE);
        h.fileRow.setVisibility(View.GONE);
        h.text.setVisibility(View.GONE);
        h.sender.setVisibility(View.GONE);
        h.time.setVisibility(View.GONE);
        h.status.setVisibility(View.GONE);
        h.bubble.setOnClickListener(null);
        h.bubble.setOnLongClickListener(null);

        if (m.kind == ChatMessage.Kind.SYSTEM) {
            h.text.setVisibility(View.VISIBLE);
            h.text.setText(m.text);
            h.bubble.setBackgroundResource(R.drawable.bubble_system);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            h.bubble.setLayoutParams(lp);
            return;
        }

        if (!m.mine) {
            h.sender.setVisibility(View.VISIBLE);
            h.sender.setText(m.sender);
        }
        h.time.setVisibility(View.VISIBLE);
        h.time.setText(m.time);
        h.bubble.setBackgroundResource(m.mine ? R.drawable.bubble_out : R.drawable.bubble_in);
        lp.gravity = m.mine ? Gravity.END : Gravity.START;
        h.bubble.setLayoutParams(lp);
        h.bubble.setOnLongClickListener(v -> {
            onLongClick.onClick(m);
            return true;
        });

        if (m.mine) {
            h.status.setVisibility(View.VISIBLE);
            if (m.status >= ChatMessage.STATUS_DELIVERED) {
                h.status.setImageResource(R.drawable.ic_check_double);
            } else {
                h.status.setImageResource(R.drawable.ic_check_single);
            }
            int tint = m.status == ChatMessage.STATUS_READ ? 0xFF2196F3 : 0xFF90A4AE;
            h.status.setColorFilter(tint);
        }

        switch (m.kind) {
            case TEXT:
                h.text.setVisibility(View.VISIBLE);
                h.text.setText(m.text);
                break;
            case IMAGE:
                h.image.setVisibility(View.VISIBLE);
                Bitmap bmp = m.filePath != null ? thumb(m.filePath) : null;
                if (bmp != null) {
                    h.image.setImageBitmap(bmp);
                } else {
                    h.image.setImageResource(R.drawable.ic_image);
                }
                h.bubble.setOnClickListener(v -> onClick.onClick(m));
                break;
            case FILE:
                h.fileRow.setVisibility(View.VISIBLE);
                h.fileIcon.setImageResource(R.drawable.ic_file);
                h.fileName.setText(m.text);
                h.fileSize.setText(formatSize(m.fileSize));
                h.bubble.setOnClickListener(v -> onClick.onClick(m));
                break;
            case VOICE:
                h.fileRow.setVisibility(View.VISIBLE);
                boolean playing = m.filePath != null && m.filePath.equals(playingPath);
                h.fileIcon.setImageResource(playing ? R.drawable.ic_stop : R.drawable.ic_play);
                h.fileName.setText(h.itemView.getContext().getString(R.string.voice_message));
                h.fileSize.setText(formatSize(m.fileSize));
                h.bubble.setOnClickListener(v -> togglePlay(m));
                break;
        }
    }

    private static Bitmap thumb(String path) {
        Bitmap cached = THUMBS.get(path);
        if (cached != null) return cached;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            int sample = 1;
            while (bounds.outWidth / sample > 640 || bounds.outHeight / sample > 640) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeFile(path, opts);
            if (b != null) THUMBS.put(path, b);
            return b;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    @Override
    public int getItemCount() {
        return messages.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final LinearLayout bubble;
        final TextView sender;
        final TextView text;
        final TextView time;
        final ImageView image;
        final View fileRow;
        final ImageView fileIcon;
        final TextView fileName;
        final TextView fileSize;
        final ImageView status;

        Holder(@NonNull View itemView) {
            super(itemView);
            bubble = itemView.findViewById(R.id.bubble);
            sender = itemView.findViewById(R.id.txtSender);
            text = itemView.findViewById(R.id.txtText);
            time = itemView.findViewById(R.id.txtTime);
            image = itemView.findViewById(R.id.imgPhoto);
            fileRow = itemView.findViewById(R.id.fileRow);
            fileIcon = itemView.findViewById(R.id.imgFileIcon);
            fileName = itemView.findViewById(R.id.txtFileName);
            fileSize = itemView.findViewById(R.id.txtFileSize);
            status = itemView.findViewById(R.id.imgStatus);
        }
    }
}

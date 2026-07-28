package com.drtawfik.securebtchat;

import android.annotation.SuppressLint;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public class ConversationAdapter extends RecyclerView.Adapter<ConversationAdapter.Holder> {

    public interface OnConvClick {
        void onClick(ChatStore.Conv conv);
    }

    private final List<ChatStore.Conv> convs = new ArrayList<>();
    private final OnConvClick onOpen;
    private final OnConvClick onLongPress;

    public ConversationAdapter(OnConvClick onOpen, OnConvClick onLongPress) {
        this.onOpen = onOpen;
        this.onLongPress = onLongPress;
    }

    @SuppressLint("NotifyDataSetChanged")
    public void setAll(List<ChatStore.Conv> all) {
        convs.clear();
        convs.addAll(all);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_conv, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        ChatStore.Conv conv = convs.get(position);
        boolean isRoom = ChatStore.ROOM_KEY.equals(conv.key);
        h.title.setText(isRoom ? h.itemView.getContext().getString(R.string.room_title) : conv.title);
        h.date.setText(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                .format(new Date(conv.updated)));
        h.icon.setImageResource(isRoom ? R.drawable.ic_host : R.drawable.ic_chat);
        h.itemView.setOnClickListener(v -> onOpen.onClick(conv));
        h.itemView.setOnLongClickListener(v -> {
            onLongPress.onClick(conv);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return convs.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView date;
        final android.widget.ImageView icon;

        Holder(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.txtConvTitle);
            date = itemView.findViewById(R.id.txtConvDate);
            icon = itemView.findViewById(R.id.imgConvIcon);
        }
    }
}

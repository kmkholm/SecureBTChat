package com.drtawfik.securebtchat;

import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

public class ConversationListActivity extends AppCompatActivity {

    private ConversationAdapter adapter;
    private View emptyView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_conversations);
        setTitle(R.string.chats_title);
        ActionBar ab = getSupportActionBar();
        if (ab != null) ab.setDisplayHomeAsUpEnabled(true);

        emptyView = findViewById(R.id.emptyConvs);
        RecyclerView list = findViewById(R.id.listConvs);
        adapter = new ConversationAdapter(this::openConversation, this::confirmDelete);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
    }

    private void reload() {
        List<ChatStore.Conv> convs = ChatStore.get(this).getConversations();
        adapter.setAll(convs);
        emptyView.setVisibility(convs.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void openConversation(ChatStore.Conv conv) {
        Intent i = new Intent(this, ChatActivity.class);
        i.putExtra(ChatActivity.EXTRA_CONV, conv.key);
        i.putExtra(ChatActivity.EXTRA_TITLE, conv.title);
        startActivity(i);
    }

    private void confirmDelete(ChatStore.Conv conv) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(conv.title)
                .setMessage(R.string.delete_conv_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    ChatStore.get(this).deleteConversation(conv.key);
                    reload();
                })
                .show();
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onResume() {
        super.onResume();
        App.purgeExpired(this);
        reload();
    }
}

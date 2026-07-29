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
        adapter = new ConversationAdapter(this::openConversation, this::showConvOptions);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
    }

    private void reload() {
        List<ChatStore.Conv> convs = ChatStore.get(this).getConversations();
        adapter.setAll(convs);
        emptyView.setVisibility(convs.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void openConversation(ChatStore.Conv conv) {
        if (LockManager.isConvLocked(this, conv.key)) {
            promptConvPassword(conv);
        } else {
            reallyOpen(conv);
        }
    }

    private void reallyOpen(ChatStore.Conv conv) {
        Intent i = new Intent(this, ChatActivity.class);
        i.putExtra(ChatActivity.EXTRA_CONV, conv.key);
        i.putExtra(ChatActivity.EXTRA_TITLE, conv.title);
        startActivity(i);
    }

    private void promptConvPassword(ChatStore.Conv conv) {
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint(R.string.conv_password_hint);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.conv_locked_title)
                .setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.lock_unlock, (d, w) -> {
                    if (LockManager.checkConvLock(this, conv.key, input.getText().toString())) {
                        reallyOpen(conv);
                    } else {
                        android.widget.Toast.makeText(this, R.string.lock_wrong,
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void showConvOptions(ChatStore.Conv conv) {
        boolean locked = LockManager.isConvLocked(this, conv.key);
        String[] items = {
                getString(locked ? R.string.conv_unlock : R.string.conv_lock),
                getString(R.string.delete)
        };
        new MaterialAlertDialogBuilder(this)
                .setTitle(conv.title)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        if (locked) confirmUnlockConv(conv);
                        else promptSetConvPassword(conv);
                    } else {
                        confirmDelete(conv);
                    }
                })
                .show();
    }

    private void promptSetConvPassword(ChatStore.Conv conv) {
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint(R.string.conv_password_hint);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.conv_lock)
                .setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String pw = input.getText().toString();
                    if (pw.length() >= 4) {
                        LockManager.setConvLock(this, conv.key, pw);
                        android.widget.Toast.makeText(this, R.string.conv_locked_ok,
                                android.widget.Toast.LENGTH_SHORT).show();
                    } else {
                        android.widget.Toast.makeText(this, R.string.app_lock_too_short,
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void confirmUnlockConv(ChatStore.Conv conv) {
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint(R.string.conv_password_hint);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.conv_unlock)
                .setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.conv_unlock, (d, w) -> {
                    if (LockManager.checkConvLock(this, conv.key, input.getText().toString())) {
                        LockManager.clearConvLock(this, conv.key);
                        android.widget.Toast.makeText(this, R.string.conv_unlocked_ok,
                                android.widget.Toast.LENGTH_SHORT).show();
                    } else {
                        android.widget.Toast.makeText(this, R.string.lock_wrong,
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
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

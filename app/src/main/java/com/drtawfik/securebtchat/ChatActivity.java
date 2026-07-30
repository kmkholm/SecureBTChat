package com.drtawfik.securebtchat;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

public class ChatActivity extends AppCompatActivity implements BluetoothChatService.Listener {

    public static final String EXTRA_CONV = "conv";
    public static final String EXTRA_TITLE = "conv_title";

    private MessageAdapter adapter;
    private RecyclerView list;
    private String archiveConv; // non-null => viewing stored history, not the live session

    private MediaRecorder recorder;
    private File recordFile;
    private boolean recording = false;
    private ImageButton btnMic;
    private EditText inputField;

    private final ActivityResultLauncher<String> micPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) startRecording();
                else Toast.makeText(this, R.string.mic_permission_needed, Toast.LENGTH_LONG).show();
            });

    private final ActivityResultLauncher<String> pickImage =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) sendUri(uri, true);
            });

    private final ActivityResultLauncher<String> pickFile =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) sendUri(uri, false);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        String conv = getIntent().getStringExtra(EXTRA_CONV);
        String active = BluetoothChatService.get().getActiveConv();
        boolean isLive = conv == null || conv.equals(active);
        archiveConv = isLive ? null : conv;

        String convTitle = getIntent().getStringExtra(EXTRA_TITLE);
        setTitle(archiveConv != null && convTitle != null ? convTitle : getString(R.string.chat_title));
        ActionBar ab = getSupportActionBar();
        if (ab != null) ab.setDisplayHomeAsUpEnabled(true);

        list = findViewById(R.id.listMessages);
        EditText input = findViewById(R.id.editMessage);
        inputField = input;
        ImageButton btnSend = findViewById(R.id.btnSend);
        ImageButton btnAttach = findViewById(R.id.btnAttach);
        btnMic = findViewById(R.id.btnMic);

        adapter = new MessageAdapter(this::onMessageClicked, this::showMessageOptions);
        LinearLayoutManager lm = new LinearLayoutManager(this);
        lm.setStackFromEnd(true);
        list.setLayoutManager(lm);
        list.setAdapter(adapter);

        if (archiveConv != null) {
            input.setEnabled(false);
            input.setHint(R.string.readonly_hint);
            btnSend.setAlpha(0.35f);
            btnAttach.setAlpha(0.35f);
            btnMic.setAlpha(0.35f);
            View.OnClickListener ro = v ->
                    Toast.makeText(this, R.string.readonly_hint, Toast.LENGTH_SHORT).show();
            btnSend.setOnClickListener(ro);
            btnAttach.setOnClickListener(ro);
            btnMic.setOnClickListener(ro);
            return;
        }

        btnMic.setOnClickListener(v -> {
            if (recording) {
                stopRecordingAndSend();
            } else if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED) {
                startRecording();
            } else {
                micPermission.launch(Manifest.permission.RECORD_AUDIO);
            }
        });

        btnSend.setOnClickListener(v -> {
            String text = input.getText().toString();
            if (!TextUtils.isEmpty(text.trim())) {
                BluetoothChatService.get().sendMessage(text);
                input.setText("");
            }
        });

        btnAttach.setOnClickListener(v -> {
            PopupMenu menu = new PopupMenu(this, v);
            menu.getMenu().add(0, 1, 0, R.string.attach_image);
            menu.getMenu().add(0, 2, 1, R.string.attach_file);
            menu.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 1) pickImage.launch("image/*");
                else pickFile.launch("*/*");
                return true;
            });
            menu.show();
        });
    }

    // ---- voice recording ----

    private void startRecording() {
        try {
            File dir = new File(getExternalFilesDir(null), "sent");
            if (!dir.exists()) dir.mkdirs();
            recordFile = new File(dir, "voice_" + System.currentTimeMillis() + ".m4a");
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(64000);
            recorder.setAudioSamplingRate(44100);
            recorder.setOutputFile(recordFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            recording = true;
            btnMic.setColorFilter(Color.RED);
            inputField.setHint(R.string.recording_hint);
        } catch (Exception e) {
            releaseRecorder();
            Toast.makeText(this, R.string.record_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void stopRecordingAndSend() {
        boolean ok = true;
        try {
            recorder.stop();
        } catch (Exception e) {
            ok = false;
        }
        releaseRecorder();
        if (ok && recordFile != null && recordFile.length() > 200) {
            File f = recordFile;
            new Thread(() -> {
                try {
                    byte[] data = java.nio.file.Files.readAllBytes(f.toPath());
                    if (data.length > BluetoothChatService.MAX_FILE_BYTES) {
                        runOnUiThread(() -> Toast.makeText(this, R.string.file_too_big, Toast.LENGTH_LONG).show());
                        return;
                    }
                    BluetoothChatService.get().sendFile(f.getName(), "audio/mp4", data, f.getAbsolutePath());
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, R.string.record_failed, Toast.LENGTH_SHORT).show());
                }
            }, "voice-send").start();
        }
    }

    private void releaseRecorder() {
        if (recorder != null) {
            try {
                recorder.release();
            } catch (Exception ignored) {
            }
            recorder = null;
        }
        recording = false;
        if (btnMic != null) {
            btnMic.clearColorFilter();
        }
        if (inputField != null) inputField.setHint(R.string.message_hint);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (recording) {
            try {
                recorder.stop();
            } catch (Exception ignored) {
            }
            releaseRecorder();
        }
        adapter.stopPlayback();
    }

    // ---- attachments ----

    private void sendUri(Uri uri, boolean isImage) {
        new Thread(() -> {
            try {
                String name = queryName(uri);
                String mime = getContentResolver().getType(uri);
                if (mime == null) mime = isImage ? "image/jpeg" : "application/octet-stream";
                byte[] data = readAll(uri);
                if (data == null) throw new IOException("read failed");

                if (mime.startsWith("image/") && data.length > 1_500_000) {
                    byte[] compressed = compressImage(data);
                    if (compressed != null) {
                        data = compressed;
                        mime = "image/jpeg";
                        if (!name.toLowerCase().endsWith(".jpg")) name = name + ".jpg";
                    }
                }
                if (data.length > BluetoothChatService.MAX_FILE_BYTES) {
                    runOnUiThread(() -> Toast.makeText(this, R.string.file_too_big, Toast.LENGTH_LONG).show());
                    return;
                }

                // Keep a local copy so we can render our own bubble.
                File dir = new File(getExternalFilesDir(null), "sent");
                if (!dir.exists()) dir.mkdirs();
                File copy = new File(dir, System.currentTimeMillis() + "_" + name.replaceAll("[\\\\/:*?\"<>|]", "_"));
                try (FileOutputStream fos = new FileOutputStream(copy)) {
                    fos.write(data);
                }
                BluetoothChatService.get().sendFile(name, mime, data, copy.getAbsolutePath());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, R.string.attach_failed, Toast.LENGTH_LONG).show());
            }
        }, "attach").start();
    }

    private String queryName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0 && c.getString(idx) != null) return c.getString(idx);
            }
        } catch (Exception ignored) {
        }
        return "file_" + System.currentTimeMillis();
    }

    private byte[] readAll(Uri uri) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > BluetoothChatService.MAX_FILE_BYTES + 1_000_000) throw new IOException("too big");
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }

    private byte[] compressImage(byte[] data) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            int sample = 1;
            while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            if (bmp == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 85, bos);
            bmp.recycle();
            return bos.toByteArray();
        } catch (OutOfMemoryError | Exception e) {
            return null;
        }
    }

    // ---- message long-press options ----

    private void showMessageOptions(ChatMessage m) {
        java.util.ArrayList<String> labels = new java.util.ArrayList<>();
        java.util.ArrayList<Runnable> actions = new java.util.ArrayList<>();

        if (m.kind == ChatMessage.Kind.TEXT) {
            labels.add(getString(R.string.msg_copy));
            actions.add(() -> {
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("message", m.text));
                Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
            });
        }
        if (m.filePath != null) {
            labels.add(getString(R.string.msg_open));
            actions.add(() -> onMessageClicked(m));
        }

        // Forwarding only makes sense in a group room (2+ people). In a 1:1
        // chat it would just echo the message back to the same person, so hide it.
        if (archiveConv == null && BluetoothChatService.get().getPeers().size() >= 2) {
            labels.add(getString(R.string.msg_forward));
            actions.add(() -> forwardMessage(m));
        }

        labels.add(getString(R.string.msg_delete_me));
        actions.add(() -> deleteMessage(m));

        if (m.mine && m.originId != 0 && archiveConv == null) {
            labels.add(getString(R.string.msg_delete_all));
            actions.add(() -> {
                BluetoothChatService.get().removeMessageEverywhere(m);
                adapter.setAll(BluetoothChatService.get().getHistorySnapshot());
                Toast.makeText(this, R.string.msg_deleted, Toast.LENGTH_SHORT).show();
            });
        }

        new MaterialAlertDialogBuilder(this)
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    private void forwardMessage(ChatMessage m) {
        if (BluetoothChatService.get().getPeers().isEmpty()) {
            Toast.makeText(this, R.string.no_peers, Toast.LENGTH_SHORT).show();
            return;
        }
        if (m.kind == ChatMessage.Kind.TEXT) {
            BluetoothChatService.get().sendMessage(m.text);
            Toast.makeText(this, R.string.msg_forwarded, Toast.LENGTH_SHORT).show();
        } else if (m.filePath != null) {
            new Thread(() -> {
                try {
                    byte[] data = java.nio.file.Files.readAllBytes(new File(m.filePath).toPath());
                    String mime = m.mime != null ? m.mime : "application/octet-stream";
                    BluetoothChatService.get().sendFile(m.text, mime, data, m.filePath);
                    runOnUiThread(() ->
                            Toast.makeText(this, R.string.msg_forwarded, Toast.LENGTH_SHORT).show());
                } catch (Exception e) {
                    runOnUiThread(() ->
                            Toast.makeText(this, R.string.attach_failed, Toast.LENGTH_SHORT).show());
                }
            }, "forward").start();
        }
        // If we're viewing an archive while connected elsewhere, the message goes
        // to the currently connected chat.
    }

    private void deleteMessage(ChatMessage m) {
        if (archiveConv != null) {
            new Thread(() -> {
                ChatStore.get(this).deleteMessage(archiveConv, m.ts, m.mine);
                runOnUiThread(() -> adapter.setAll(ChatStore.get(this).getMessages(archiveConv)));
            }, "del").start();
        } else {
            BluetoothChatService.get().removeMessage(m);
            adapter.setAll(BluetoothChatService.get().getHistorySnapshot());
        }
        Toast.makeText(this, R.string.msg_deleted, Toast.LENGTH_SHORT).show();
    }

    // ---- auto-delete ticker (disappearing messages) ----

    private final android.os.Handler purgeHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable purgeTick = new Runnable() {
        @Override
        public void run() {
            long ttl = App.getAutoDeleteTtl(ChatActivity.this);
            if (ttl > 0) {
                long cutoff = System.currentTimeMillis() - ttl;
                if (archiveConv != null) {
                    new Thread(() -> {
                        ChatStore.get(ChatActivity.this).purgeOlderThan(cutoff);
                        runOnUiThread(() ->
                                adapter.setAll(ChatStore.get(ChatActivity.this).getMessages(archiveConv)));
                    }, "purge").start();
                } else {
                    BluetoothChatService.get().purgeLive(cutoff);
                    new Thread(() -> {
                        try {
                            ChatStore.get(ChatActivity.this).purgeOlderThan(cutoff);
                        } catch (Exception ignored) {
                        }
                    }, "purge").start();
                    adapter.setAll(BluetoothChatService.get().getHistorySnapshot());
                }
            }
            purgeHandler.postDelayed(this, 30_000);
        }
    };

    // ---- opening received files ----

    private void onMessageClicked(ChatMessage m) {
        if (m.filePath == null) return;
        File f = new File(m.filePath);
        if (!f.exists()) return;
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, m.mime != null ? m.mime : "*/*");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(view, null));
        } catch (Exception e) {
            Toast.makeText(this, R.string.open_failed, Toast.LENGTH_SHORT).show();
        }
    }

    // ---- toolbar ----

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.chat_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.action_call) {
            startVoiceCall();
            return true;
        } else if (item.getItemId() == R.id.action_safety) {
            showSafetyCodes();
            return true;
        } else if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private final ActivityResultLauncher<String> callMicPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) doStartCall();
                else Toast.makeText(this, R.string.mic_permission_needed, Toast.LENGTH_LONG).show();
            });

    private void startVoiceCall() {
        if (archiveConv != null) {
            Toast.makeText(this, R.string.readonly_hint, Toast.LENGTH_SHORT).show();
            return;
        }
        if (BluetoothChatService.get().getPeers().isEmpty()) {
            Toast.makeText(this, R.string.no_peers, Toast.LENGTH_SHORT).show();
            return;
        }
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            callMicPermission.launch(Manifest.permission.RECORD_AUDIO);
            return;
        }
        doStartCall();
    }

    private void doStartCall() {
        if (!BluetoothChatService.get().startCall()) {
            Toast.makeText(this, R.string.call_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void showSafetyCodes() {
        List<BluetoothChatService.Peer> peers = BluetoothChatService.get().getPeers();
        StringBuilder sb = new StringBuilder(getString(R.string.safety_explain)).append("\n\n");
        if (peers.isEmpty()) {
            sb.append(getString(R.string.no_peers));
        } else {
            for (BluetoothChatService.Peer p : peers) {
                sb.append(p.name).append(" :  ").append(p.getSafetyCode()).append('\n');
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.safety_title)
                .setMessage(sb.toString())
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void refreshSubtitle() {
        ActionBar ab = getSupportActionBar();
        if (ab == null) return;
        if (archiveConv != null) {
            ab.setSubtitle(R.string.archive_subtitle);
            return;
        }
        List<BluetoothChatService.Peer> peers = BluetoothChatService.get().getPeers();
        if (peers.isEmpty()) {
            ab.setSubtitle(R.string.presence_offline);
        } else {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < peers.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(peers.get(i).name);
            }
            ab.setSubtitle(getString(R.string.presence_online, sb.toString()));
        }
    }

    // ---- service listener ----

    @Override
    public void onPeersChanged() {
        refreshSubtitle();
    }

    @Override
    public void onChatMessage(ChatMessage m) {
        adapter.add(m);
        list.scrollToPosition(adapter.getItemCount() - 1);
    }

    @Override
    public void onHistoryChanged() {
        if (archiveConv == null) {
            adapter.setAll(BluetoothChatService.get().getHistorySnapshot());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (archiveConv != null) {
            adapter.setAll(ChatStore.get(this).getMessages(archiveConv));
        } else {
            BluetoothChatService.get().setListener(this);
            adapter.setAll(BluetoothChatService.get().getHistorySnapshot());
        }
        if (adapter.getItemCount() > 0) list.scrollToPosition(adapter.getItemCount() - 1);
        refreshSubtitle();
        if (archiveConv == null) BluetoothChatService.get().setChatForeground(true);
        purgeHandler.removeCallbacks(purgeTick);
        purgeHandler.postDelayed(purgeTick, 5_000);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (archiveConv == null) BluetoothChatService.get().setChatForeground(false);
        purgeHandler.removeCallbacks(purgeTick);
    }
}

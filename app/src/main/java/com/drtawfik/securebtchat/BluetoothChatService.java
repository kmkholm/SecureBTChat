package com.drtawfik.securebtchat;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Singleton managing all Bluetooth Classic (RFCOMM) links.
 *
 * Host mode: accepts multiple clients (star topology) and relays messages
 * between them, re-encrypting per link. Client mode: one link to the host.
 * Every link gets its own {@link CryptoSession}; plaintext never touches
 * the radio.
 *
 * Wire format per frame: type(1) | length(4) | payload(length)
 * TEXT plaintext:  sender \0 text                     (UTF-8)
 * FILE plaintext:  sender \0 fileName \0 mime \0 rawFileBytes
 */
@SuppressLint("MissingPermission")
public class BluetoothChatService {

    private static final UUID SERVICE_UUID = UUID.fromString("7f4e5d3a-9b2c-4c81-a5e7-2d1f0c9b8a76");
    public static final int MAX_FILE_BYTES = 10 * 1024 * 1024;
    private static final int MAX_FRAME = MAX_FILE_BYTES + 4096;
    private static final char SEP = '\0';

    private static final byte TYPE_PUBKEY = 1;
    private static final byte TYPE_MSG = 2;
    private static final byte TYPE_HELLO = 3;
    private static final byte TYPE_FILE = 4;
    private static final byte TYPE_DELETE = 5;

    private static BluetoothChatService instance;

    public static synchronized BluetoothChatService get() {
        if (instance == null) instance = new BluetoothChatService();
        return instance;
    }

    public interface Listener {
        void onPeersChanged();

        void onChatMessage(ChatMessage m);

        default void onHistoryChanged() {
        }
    }

    public class Peer {
        public volatile String name = "?";
        final BluetoothSocket socket;
        final DataInputStream in;
        final DataOutputStream out;
        final CryptoSession crypto;
        public volatile boolean ready = false;

        Peer(BluetoothSocket socket) throws IOException, GeneralSecurityException {
            this.socket = socket;
            this.in = new DataInputStream(socket.getInputStream());
            this.out = new DataOutputStream(socket.getOutputStream());
            this.crypto = new CryptoSession();
        }

        public String getSafetyCode() {
            return crypto.getSafetyCode();
        }

        synchronized void sendFrame(byte type, byte[] payload) throws IOException {
            out.writeByte(type);
            out.writeInt(payload.length);
            out.write(payload);
            out.flush();
        }

        void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private final List<Peer> peers = new CopyOnWriteArrayList<>();
    private final List<ChatMessage> history = new ArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());

    private Context appContext;
    private volatile Listener listener;
    private BluetoothServerSocket serverSocket;
    private volatile boolean hosting = false;
    private volatile String myName = "Me";
    private volatile String activeConv = null;
    private volatile String activeTitle = null;

    public String getActiveConv() {
        return activeConv;
    }

    public void init(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public void setMyName(String name) {
        if (name != null && !name.trim().isEmpty()) myName = name.trim();
    }

    public String getMyName() {
        return myName;
    }

    public boolean isHosting() {
        return hosting;
    }

    public List<Peer> getPeers() {
        List<Peer> ready = new ArrayList<>();
        for (Peer p : peers) if (p.ready) ready.add(p);
        return ready;
    }

    public List<ChatMessage> getHistorySnapshot() {
        synchronized (history) {
            return new ArrayList<>(history);
        }
    }

    /** Remove one message from the live transcript and the stored archive. */
    public void removeMessage(ChatMessage m) {
        synchronized (history) {
            history.remove(m);
        }
        String conv = activeConv;
        if (conv != null) {
            new Thread(() -> {
                try {
                    ChatStore.get(appContext).deleteMessage(conv, m.ts, m.mine);
                } catch (Exception ignored) {
                }
            }, "del-msg").start();
        }
    }

    /** Auto-delete: drop live transcript entries older than cutoff. */
    public void purgeLive(long cutoff) {
        synchronized (history) {
            history.removeIf(x -> x.kind != ChatMessage.Kind.SYSTEM && x.ts < cutoff);
        }
    }

    /** Delete my own message on this device AND on every connected device. */
    public void removeMessageEverywhere(ChatMessage m) {
        removeMessage(m);
        if (m.mine && m.originId != 0) {
            byte[] plain = (myName + SEP + m.originId).getBytes(StandardCharsets.UTF_8);
            broadcast(TYPE_DELETE, plain);
        }
    }

    private void notifyHistoryChanged() {
        main.post(() -> {
            Listener l = listener;
            if (l != null) l.onHistoryChanged();
        });
    }

    // ---------------- Host ----------------

    public synchronized void startHost(BluetoothAdapter adapter) {
        if (hosting) return;
        hosting = true;
        activeConv = ChatStore.ROOM_KEY;
        activeTitle = appContext.getString(R.string.room_title);
        postSystem(appContext.getString(R.string.sys_hosting));
        Thread t = new Thread(() -> {
            try {
                serverSocket = adapter.listenUsingRfcommWithServiceRecord("SecureBTChat", SERVICE_UUID);
                while (hosting) {
                    BluetoothSocket socket = serverSocket.accept();
                    new Thread(() -> handleSocket(socket)).start();
                }
            } catch (IOException e) {
                if (hosting) {
                    postSystem(appContext.getString(R.string.sys_host_stopped));
                }
                hosting = false;
            }
        }, "bt-accept");
        t.setDaemon(true);
        t.start();
    }

    // ---------------- Client ----------------

    public void connectTo(BluetoothAdapter adapter, BluetoothDevice device) {
        activeConv = device.getAddress();
        activeTitle = safeName(device);
        postSystem(appContext.getString(R.string.sys_connecting, safeName(device)));
        Thread t = new Thread(() -> {
            try {
                adapter.cancelDiscovery();
                BluetoothSocket socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID);
                socket.connect();
                handleSocket(socket);
            } catch (IOException e) {
                postSystem(appContext.getString(R.string.sys_connect_failed, safeName(device)));
            }
        }, "bt-connect");
        t.setDaemon(true);
        t.start();
    }

    private String safeName(BluetoothDevice device) {
        try {
            String n = device.getName();
            return n != null ? n : device.getAddress();
        } catch (SecurityException e) {
            return device.getAddress();
        }
    }

    // ---------------- Shared link handling ----------------

    private void handleSocket(BluetoothSocket socket) {
        Peer peer;
        try {
            peer = new Peer(socket);
        } catch (IOException | GeneralSecurityException e) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
            return;
        }
        peers.add(peer);
        try {
            // 1. Exchange ephemeral public keys.
            peer.sendFrame(TYPE_PUBKEY, peer.crypto.getPublicKeyEncoded());
            Frame f = readFrame(peer.in);
            if (f.type != TYPE_PUBKEY) throw new GeneralSecurityException("expected public key first");
            peer.crypto.establish(f.payload);

            // 2. Announce our display name over the encrypted channel.
            peer.sendFrame(TYPE_HELLO, peer.crypto.encrypt(myName.getBytes(StandardCharsets.UTF_8)));

            // 3. Read loop.
            while (true) {
                Frame frame = readFrame(peer.in);
                byte[] plain = peer.crypto.decrypt(frame.payload);
                if (frame.type == TYPE_HELLO) {
                    peer.name = new String(plain, StandardCharsets.UTF_8);
                    peer.ready = true;
                    if (!hosting) {
                        activeTitle = peer.name;
                        ChatStore.get(appContext).updateTitle(activeConv, peer.name);
                    }
                    postSystem(appContext.getString(R.string.sys_secure_with, peer.name, peer.getSafetyCode()));
                    notifyPeersChanged();
                } else if (frame.type == TYPE_MSG) {
                    // sender \0 originId \0 text
                    String s = new String(plain, StandardCharsets.UTF_8);
                    int a = s.indexOf(SEP);
                    int b = a < 0 ? -1 : s.indexOf(SEP, a + 1);
                    if (a >= 0 && b >= 0) {
                        String sender = s.substring(0, a);
                        long origin = parseLongSafe(s.substring(a + 1, b));
                        String text = s.substring(b + 1);
                        postMessage(ChatMessage.textIncoming(
                                sender.isEmpty() ? peer.name : sender, text, origin));
                    } else {
                        postMessage(ChatMessage.textIncoming(peer.name, s, 0));
                    }
                    if (hosting) relay(peer, TYPE_MSG, plain);
                } else if (frame.type == TYPE_FILE) {
                    handleIncomingFile(peer, plain);
                    if (hosting) relay(peer, TYPE_FILE, plain);
                } else if (frame.type == TYPE_DELETE) {
                    // sender \0 originId
                    String s = new String(plain, StandardCharsets.UTF_8);
                    int a = s.indexOf(SEP);
                    if (a >= 0) {
                        long origin = parseLongSafe(s.substring(a + 1));
                        if (origin != 0) {
                            synchronized (history) {
                                history.removeIf(x -> !x.mine && x.originId == origin);
                            }
                            String conv = activeConv;
                            if (conv != null) {
                                new Thread(() -> {
                                    try {
                                        ChatStore.get(appContext).deleteIncomingByOrigin(conv, origin);
                                    } catch (Exception ignored) {
                                    }
                                }, "del-remote").start();
                            }
                            notifyHistoryChanged();
                        }
                    }
                    if (hosting) relay(peer, TYPE_DELETE, plain);
                }
            }
        } catch (IOException e) {
            // normal disconnect
        } catch (GeneralSecurityException e) {
            postSystem(appContext.getString(R.string.sys_security_error, e.getMessage()));
        } finally {
            peers.remove(peer);
            peer.close();
            if (peer.ready) {
                postSystem(appContext.getString(R.string.sys_disconnected, peer.name));
            }
            notifyPeersChanged();
        }
    }

    /** plain = sender \0 fileName \0 mime \0 originId \0 rawBytes */
    private void handleIncomingFile(Peer peer, byte[] plain) {
        int first = indexOfNul(plain, 0);
        int second = first < 0 ? -1 : indexOfNul(plain, first + 1);
        int third = second < 0 ? -1 : indexOfNul(plain, second + 1);
        int fourth = third < 0 ? -1 : indexOfNul(plain, third + 1);
        if (fourth < 0) return;
        String sender = new String(plain, 0, first, StandardCharsets.UTF_8);
        String fileName = new String(plain, first + 1, second - first - 1, StandardCharsets.UTF_8);
        String mime = new String(plain, second + 1, third - second - 1, StandardCharsets.UTF_8);
        long origin = parseLongSafe(new String(plain, third + 1, fourth - third - 1, StandardCharsets.UTF_8));
        if (sender.isEmpty()) sender = peer.name;

        int dataLen = plain.length - fourth - 1;
        File dir = new File(appContext.getExternalFilesDir(null), "received");
        if (!dir.exists() && !dir.mkdirs()) return;
        String safeName = System.currentTimeMillis() + "_" + fileName.replaceAll("[\\\\/:*?\"<>|]", "_");
        File outFile = new File(dir, safeName);
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write(plain, fourth + 1, dataLen);
        } catch (IOException e) {
            return;
        }
        postMessage(ChatMessage.fileIncoming(sender, fileName, outFile.getAbsolutePath(), dataLen, mime, origin));
    }

    private static int indexOfNul(byte[] a, int from) {
        for (int i = from; i < a.length; i++) if (a[i] == 0) return i;
        return -1;
    }

    private static long parseLongSafe(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static class Frame {
        final byte type;
        final byte[] payload;

        Frame(byte type, byte[] payload) {
            this.type = type;
            this.payload = payload;
        }
    }

    private Frame readFrame(DataInputStream in) throws IOException {
        byte type = in.readByte();
        int len = in.readInt();
        if (len < 0 || len > MAX_FRAME) throw new IOException("bad frame length " + len);
        byte[] payload = new byte[len];
        in.readFully(payload);
        return new Frame(type, payload);
    }

    // ---------------- Sending ----------------

    public void sendMessage(String text) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return;
        ChatMessage m = ChatMessage.text(myName, trimmed, true);
        postMessage(m);
        byte[] plain = (myName + SEP + m.originId + SEP + trimmed).getBytes(StandardCharsets.UTF_8);
        broadcast(TYPE_MSG, plain);
    }

    /** data must already be fully read; localPath is our stored copy for display. */
    public void sendFile(String fileName, String mime, byte[] data, String localPath) {
        ChatMessage m = ChatMessage.file(myName, fileName, localPath, data.length, mime, true);
        postMessage(m);
        byte[] header = (myName + SEP + fileName + SEP + mime + SEP + m.originId + SEP)
                .getBytes(StandardCharsets.UTF_8);
        byte[] plain = new byte[header.length + data.length];
        System.arraycopy(header, 0, plain, 0, header.length);
        System.arraycopy(data, 0, plain, header.length, data.length);
        broadcast(TYPE_FILE, plain);
    }

    private void broadcast(byte type, byte[] plain) {
        new Thread(() -> {
            for (Peer p : peers) {
                if (!p.ready) continue;
                try {
                    p.sendFrame(type, p.crypto.encrypt(plain));
                } catch (IOException | GeneralSecurityException e) {
                    p.close();
                }
            }
        }, "bt-send").start();
    }

    /** Host: forward a client's payload to all other clients, re-encrypted per link. */
    private void relay(Peer from, byte type, byte[] plain) {
        for (Peer p : peers) {
            if (p == from || !p.ready) continue;
            try {
                p.sendFrame(type, p.crypto.encrypt(plain));
            } catch (IOException | GeneralSecurityException e) {
                p.close();
            }
        }
    }

    // ---------------- Teardown ----------------

    public synchronized void stopAll() {
        hosting = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {
        }
        serverSocket = null;
        for (Peer p : peers) p.close();
        peers.clear();
        synchronized (history) {
            history.clear();
        }
        notifyPeersChanged();
    }

    // ---------------- Events ----------------

    private void postSystem(String text) {
        postMessage(ChatMessage.system(text));
    }

    private void postMessage(ChatMessage m) {
        synchronized (history) {
            history.add(m);
        }
        if (m.kind != ChatMessage.Kind.SYSTEM && activeConv != null && isHistoryEnabled()) {
            try {
                ChatStore.get(appContext).saveMessage(activeConv, activeTitle, m);
            } catch (Exception ignored) {
            }
        }
        main.post(() -> {
            Listener l = listener;
            if (l != null) l.onChatMessage(m);
        });
    }

    private boolean isHistoryEnabled() {
        return appContext.getSharedPreferences(App.PREFS, Context.MODE_PRIVATE)
                .getBoolean(App.KEY_SAVE_HISTORY, true);
    }

    private void notifyPeersChanged() {
        main.post(() -> {
            Listener l = listener;
            if (l != null) l.onPeersChanged();
        });
    }
}

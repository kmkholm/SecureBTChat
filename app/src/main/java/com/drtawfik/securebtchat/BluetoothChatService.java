package com.drtawfik.securebtchat;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.drtawfik.securebtchat.net.BtLink;
import com.drtawfik.securebtchat.net.Link;
import com.drtawfik.securebtchat.net.TcpLink;
import com.drtawfik.securebtchat.net.WifiTransport;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Singleton managing all peer links, over either transport:
 *   - Bluetooth Classic (RFCOMM), or
 *   - TCP over Wi-Fi / local hotspot.
 *
 * The same end-to-end encryption, framing, chat features, and voice calls run
 * over both — the transport only differs in how the {@link Link} is created.
 *
 * Host mode: accepts multiple clients (star topology) and relays messages
 * between them, re-encrypting per link. Client mode: one link to the host.
 *
 * Wire format per frame: type(1) | length(4) | payload(length)
 * TEXT plaintext:  sender \0 originId \0 text
 * FILE plaintext:  sender \0 fileName \0 mime \0 originId \0 rawBytes
 */
@SuppressLint("MissingPermission")
public class BluetoothChatService {

    private static final UUID SERVICE_UUID = UUID.fromString("7f4e5d3a-9b2c-4c81-a5e7-2d1f0c9b8a76");
    public static final int WIFI_PORT = 8899;
    public static final int MAX_FILE_BYTES = 10 * 1024 * 1024;
    private static final int MAX_FRAME = MAX_FILE_BYTES + 4096;
    private static final char SEP = '\0';

    private static final byte TYPE_PUBKEY = 1;
    private static final byte TYPE_MSG = 2;
    private static final byte TYPE_HELLO = 3;
    private static final byte TYPE_FILE = 4;
    private static final byte TYPE_DELETE = 5;
    private static final byte TYPE_CALL_OFFER = 6;
    private static final byte TYPE_CALL_ANSWER = 7;
    private static final byte TYPE_CALL_END = 8;
    private static final byte TYPE_AUDIO = 9;
    private static final byte TYPE_ACK = 10; // read receipts: originId \0 state (1=delivered,2=read)

    // Call states
    public static final int CALL_IDLE = 0;
    public static final int CALL_OUTGOING = 1;
    public static final int CALL_INCOMING = 2;
    public static final int CALL_ACTIVE = 3;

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

    public interface CallListener {
        void onCallStateChanged(int state, String peerName);
    }

    public class Peer {
        public volatile String name = "?";
        final Link link;
        final DataInputStream in;
        final DataOutputStream out;
        final CryptoSession crypto;
        public volatile boolean ready = false;
        // originIds received from this peer that still owe a "read" receipt.
        final java.util.Set<Long> pendingRead = new java.util.concurrent.ConcurrentSkipListSet<>();
        // All outbound frames for this peer go through ONE thread, so the
        // encryption sequence number is always assigned in send order — no
        // matter how many threads (text, audio, acks, calls) send at once.
        private final java.util.concurrent.ExecutorService sendExec =
                java.util.concurrent.Executors.newSingleThreadExecutor();

        Peer(Link link) throws IOException, GeneralSecurityException {
            this.link = link;
            this.in = new DataInputStream(link.input());
            this.out = new DataOutputStream(link.output());
            this.crypto = new CryptoSession();
        }

        public String getSafetyCode() {
            return crypto.getSafetyCode();
        }

        public String address() {
            return link.address();
        }

        /** Raw (un-encrypted) frame — only used for the public-key handshake. */
        synchronized void sendRaw(byte type, byte[] payload) throws IOException {
            out.writeByte(type);
            out.writeInt(payload.length);
            out.write(payload);
            out.flush();
        }

        /** Encrypt then send atomically (used synchronously during handshake). */
        synchronized void sendEncrypted(byte type, byte[] plain)
                throws IOException, GeneralSecurityException {
            byte[] ct = crypto.encrypt(plain);
            out.writeByte(type);
            out.writeInt(ct.length);
            out.write(ct);
            out.flush();
        }

        /**
         * Queue an encrypted frame on the peer's single send thread. This is
         * the normal path once the session is established: it guarantees the
         * sequence numbers go out strictly in submission order.
         */
        void enqueue(byte type, byte[] plain) {
            try {
                sendExec.execute(() -> {
                    try {
                        sendEncrypted(type, plain);
                    } catch (Exception e) {
                        close();
                    }
                });
            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                // executor shut down — peer is closing
            }
        }

        void close() {
            sendExec.shutdownNow();
            try {
                link.close();
            } catch (IOException ignored) {
            }
        }
    }

    private final List<Peer> peers = new CopyOnWriteArrayList<>();
    private final List<ChatMessage> history = new ArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());

    private Context appContext;
    private volatile Listener listener;
    private volatile CallListener callListener;
    private BluetoothServerSocket serverSocket;
    private ServerSocket wifiServerSocket;
    private WifiTransport wifi;
    private volatile boolean hosting = false;
    private volatile boolean wifiMode = false;
    private volatile String myName = "Me";
    private volatile String activeConv = null;
    private volatile String activeTitle = null;
    private volatile boolean chatForeground = false;

    // Call state
    private volatile int callState = CALL_IDLE;
    private volatile Peer callPeer;
    private VoiceEngine voice;

    public String getActiveConv() {
        return activeConv;
    }

    public void init(Context context) {
        this.appContext = context.getApplicationContext();
        if (wifi == null) wifi = new WifiTransport(appContext);
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public void setCallListener(CallListener l) {
        this.callListener = l;
    }

    public CallListener getCallListener() {
        return callListener;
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

    public WifiTransport wifi() {
        return wifi;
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

    public void purgeLive(long cutoff) {
        synchronized (history) {
            history.removeIf(x -> x.kind != ChatMessage.Kind.SYSTEM && x.ts < cutoff);
        }
    }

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

    // ---------------- Read receipts ----------------

    /** Called by ChatActivity so we know when to send "read" receipts. */
    public void setChatForeground(boolean fg) {
        chatForeground = fg;
        if (fg) {
            for (Peer p : peers) {
                if (!p.ready) continue;
                for (Long origin : p.pendingRead) {
                    sendAck(p, origin, ChatMessage.STATUS_READ);
                }
                p.pendingRead.clear();
            }
        }
    }

    private void sendAck(Peer peer, long origin, int state) {
        peer.enqueue(TYPE_ACK, (String.valueOf(origin) + SEP + state).getBytes(StandardCharsets.UTF_8));
    }

    private void updateMineStatus(long origin, int state) {
        boolean changed = false;
        synchronized (history) {
            for (ChatMessage m : history) {
                if (m.mine && m.originId == origin && m.status < state) {
                    m.status = state;
                    changed = true;
                }
            }
        }
        if (changed) notifyHistoryChanged();
    }

    // ---------------- Bluetooth host / client ----------------

    public synchronized void startHost(BluetoothAdapter adapter) {
        if (hosting) return;
        hosting = true;
        wifiMode = false;
        activeConv = ChatStore.ROOM_KEY;
        activeTitle = appContext.getString(R.string.room_title);
        postSystem(appContext.getString(R.string.sys_hosting));
        Thread t = new Thread(() -> {
            try {
                serverSocket = adapter.listenUsingRfcommWithServiceRecord("SecureBTChat", SERVICE_UUID);
                while (hosting) {
                    BluetoothSocket socket = serverSocket.accept();
                    new Thread(() -> handleLink(new BtLink(socket))).start();
                }
            } catch (IOException e) {
                if (hosting) postSystem(appContext.getString(R.string.sys_host_stopped));
                hosting = false;
            }
        }, "bt-accept");
        t.setDaemon(true);
        t.start();
    }

    public void connectTo(BluetoothAdapter adapter, BluetoothDevice device) {
        closeClientLinks();
        activeConv = device.getAddress();
        activeTitle = safeName(device);
        wifiMode = false;
        postSystem(appContext.getString(R.string.sys_connecting, safeName(device)));
        Thread t = new Thread(() -> {
            try {
                adapter.cancelDiscovery();
                BluetoothSocket socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID);
                socket.connect();
                handleLink(new BtLink(socket));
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

    // ---------------- Wi-Fi host / client ----------------

    public synchronized void startWifiHost() {
        if (hosting) return;
        hosting = true;
        wifiMode = true;
        activeConv = ChatStore.ROOM_KEY;
        activeTitle = appContext.getString(R.string.room_title);
        postSystem(appContext.getString(R.string.sys_hosting));
        Thread t = new Thread(() -> {
            try {
                wifiServerSocket = new ServerSocket();
                wifiServerSocket.setReuseAddress(true);
                wifiServerSocket.bind(new InetSocketAddress(WIFI_PORT));
                if (wifi != null) wifi.registerService(WIFI_PORT);
                while (hosting) {
                    Socket socket = wifiServerSocket.accept();
                    new Thread(() -> handleLink(new TcpLink(socket))).start();
                }
            } catch (IOException e) {
                if (hosting) postSystem(appContext.getString(R.string.sys_host_stopped));
                hosting = false;
            }
        }, "wifi-accept");
        t.setDaemon(true);
        t.start();
    }

    /** Connect over Wi-Fi to an explicit host:port. */
    public void connectWifi(String host, int port, String displayTitle) {
        closeClientLinks();
        activeConv = "wifi:" + host;
        activeTitle = displayTitle != null ? displayTitle : host;
        wifiMode = true;
        postSystem(appContext.getString(R.string.sys_connecting, activeTitle));
        Thread t = new Thread(() -> {
            try {
                Socket socket = new Socket();
                socket.connect(new InetSocketAddress(host, port), 8000);
                handleLink(new TcpLink(socket));
            } catch (IOException e) {
                postSystem(appContext.getString(R.string.sys_connect_failed, activeTitle));
            }
        }, "wifi-connect");
        t.setDaemon(true);
        t.start();
    }

    /** Auto-discover a Wi-Fi host via NSD and connect to the first one found. */
    public void connectWifiAuto() {
        wifiMode = true;
        postSystem(appContext.getString(R.string.wifi_searching));
        if (wifi == null) wifi = new WifiTransport(appContext);
        // NSD can report the same host several times; connect only once.
        final java.util.concurrent.atomic.AtomicBoolean connected =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        wifi.discover(new WifiTransport.Discovery() {
            @Override
            public void onHostFound(String host, int port) {
                if (connected.compareAndSet(false, true)) {
                    wifi.stopDiscovery();
                    connectWifi(host, port, host);
                }
            }

            @Override
            public void onError(String msg) {
                postSystem(appContext.getString(R.string.wifi_search_failed));
            }
        });
    }

    /** A client keeps a single link — drop any existing ones before reconnecting. */
    private void closeClientLinks() {
        if (hosting) return; // hosts legitimately hold many links
        for (Peer p : peers) p.close();
        peers.clear();
        notifyPeersChanged();
    }

    // ---------------- Shared link handling ----------------

    private void handleLink(Link link) {
        Peer peer;
        try {
            peer = new Peer(link);
        } catch (IOException | GeneralSecurityException e) {
            try {
                link.close();
            } catch (IOException ignored) {
            }
            return;
        }
        peers.add(peer);
        try {
            peer.sendRaw(TYPE_PUBKEY, peer.crypto.getPublicKeyEncoded());
            Frame f = readFrame(peer.in);
            if (f.type != TYPE_PUBKEY) throw new GeneralSecurityException("expected public key first");
            peer.crypto.establish(f.payload);

            peer.sendEncrypted(TYPE_HELLO, myName.getBytes(StandardCharsets.UTF_8));

            while (true) {
                Frame frame = readFrame(peer.in);
                byte[] plain = peer.crypto.decrypt(frame.payload);
                dispatch(peer, frame.type, plain);
            }
        } catch (IOException e) {
            // normal disconnect
        } catch (GeneralSecurityException e) {
            postSystem(appContext.getString(R.string.sys_security_error, e.getMessage()));
        } finally {
            peers.remove(peer);
            peer.close();
            if (callPeer == peer) endCallLocal(true);
            if (peer.ready) postSystem(appContext.getString(R.string.sys_disconnected, peer.name));
            notifyPeersChanged();
        }
    }

    private void dispatch(Peer peer, byte type, byte[] plain) {
        switch (type) {
            case TYPE_HELLO: {
                peer.name = new String(plain, StandardCharsets.UTF_8);
                peer.ready = true;
                // Drop any earlier connection to the SAME endpoint. Reconnects,
                // NSD firing several times, or navigating back and re-joining can
                // otherwise leave two live links to one device — and the host would
                // relay messages between them, bouncing every message forever.
                for (Peer other : peers) {
                    if (other != peer && other.address().equals(peer.address())) {
                        other.close();
                        peers.remove(other);
                    }
                }
                if (!hosting) {
                    activeTitle = peer.name;
                    ChatStore.get(appContext).updateTitle(activeConv, peer.name);
                }
                postSystem(appContext.getString(R.string.sys_secure_with, peer.name, peer.getSafetyCode()));
                notifyPeersChanged();
                break;
            }
            case TYPE_MSG: {
                String s = new String(plain, StandardCharsets.UTF_8);
                int a = s.indexOf(SEP);
                int b = a < 0 ? -1 : s.indexOf(SEP, a + 1);
                long origin = 0;
                if (a >= 0 && b >= 0) {
                    String sender = s.substring(0, a);
                    origin = parseLongSafe(s.substring(a + 1, b));
                    String text = s.substring(b + 1);
                    postMessage(ChatMessage.textIncoming(sender.isEmpty() ? peer.name : sender, text, origin));
                } else {
                    postMessage(ChatMessage.textIncoming(peer.name, s, 0));
                }
                if (origin != 0) {
                    sendAck(peer, origin, ChatMessage.STATUS_DELIVERED);
                    if (chatForeground) sendAck(peer, origin, ChatMessage.STATUS_READ);
                    else peer.pendingRead.add(origin);
                }
                if (hosting) relay(peer, TYPE_MSG, plain);
                break;
            }
            case TYPE_ACK: {
                String s = new String(plain, StandardCharsets.UTF_8);
                int a = s.indexOf(SEP);
                if (a >= 0) {
                    long origin = parseLongSafe(s.substring(0, a));
                    int state = (int) parseLongSafe(s.substring(a + 1));
                    updateMineStatus(origin, state);
                }
                break;
            }
            case TYPE_FILE: {
                handleIncomingFile(peer, plain);
                if (hosting) relay(peer, TYPE_FILE, plain);
                break;
            }
            case TYPE_DELETE: {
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
                break;
            }
            case TYPE_CALL_OFFER:
                onCallOffer(peer);
                break;
            case TYPE_CALL_ANSWER:
                onCallAnswer(peer);
                break;
            case TYPE_CALL_END:
                onCallEndRemote(peer);
                break;
            case TYPE_AUDIO:
                if (callState == CALL_ACTIVE && callPeer == peer && voice != null) {
                    voice.play(plain);
                }
                break;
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
        for (Peer p : peers) {
            if (!p.ready) continue;
            p.enqueue(type, plain);
        }
    }

    private void relay(Peer from, byte type, byte[] plain) {
        for (Peer p : peers) {
            // Never send back to the origin, and never to another link that
            // points at the same device (safety against duplicate connections).
            if (p == from || !p.ready) continue;
            if (p.address().equals(from.address())) continue;
            p.enqueue(type, plain);
        }
    }

    // ---------------- Voice calls ----------------

    public int getCallState() {
        return callState;
    }

    public String getCallPeerName() {
        Peer p = callPeer;
        return p != null ? p.name : "";
    }

    /** True if the current transport is Wi-Fi/TCP (for the call details line). */
    public boolean isWifiMode() {
        return wifiMode;
    }

    public String getCallSafetyCode() {
        Peer p = callPeer;
        return p != null ? p.getSafetyCode() : "";
    }

    public void setMicMuted(boolean m) {
        VoiceEngine v = voice;
        if (v != null) v.setMuted(m);
    }

    /** Start an outgoing call to the first ready peer (1:1). */
    public boolean startCall() {
        List<Peer> ready = getPeers();
        if (ready.isEmpty() || callState != CALL_IDLE) return false;
        Peer p = ready.get(0);
        callPeer = p;
        callState = CALL_OUTGOING;
        p.enqueue(TYPE_CALL_OFFER, new byte[]{1});
        launchCallUi();
        notifyCall();
        return true;
    }

    public void answerCall() {
        Peer p = callPeer;
        if (p == null || callState != CALL_INCOMING) return;
        p.enqueue(TYPE_CALL_ANSWER, new byte[]{1});
        startVoice(p);
        callState = CALL_ACTIVE;
        notifyCall();
    }

    public void hangUp() {
        Peer p = callPeer;
        if (p != null && callState != CALL_IDLE) {
            p.enqueue(TYPE_CALL_END, new byte[]{1});
        }
        endCallLocal(false);
    }

    private void onCallOffer(Peer peer) {
        if (callState != CALL_IDLE) {
            peer.enqueue(TYPE_CALL_END, new byte[]{1});
            return;
        }
        callPeer = peer;
        callState = CALL_INCOMING;
        launchCallUi();
        notifyCall();
    }

    private void launchCallUi() {
        try {
            android.content.Intent i = new android.content.Intent(appContext, CallActivity.class);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                    | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
            appContext.startActivity(i);
        } catch (Exception ignored) {
        }
    }

    private void onCallAnswer(Peer peer) {
        if (callState == CALL_OUTGOING && callPeer == peer) {
            startVoice(peer);
            callState = CALL_ACTIVE;
            notifyCall();
        }
    }

    private void onCallEndRemote(Peer peer) {
        if (callPeer == peer) endCallLocal(true);
    }

    private void endCallLocal(boolean remote) {
        stopVoice();
        callState = CALL_IDLE;
        callPeer = null;
        notifyCall();
    }

    private void startVoice(Peer peer) {
        stopVoice();
        voice = new VoiceEngine(bytes -> peer.enqueue(TYPE_AUDIO, bytes));
        voice.start();
    }

    private void stopVoice() {
        if (voice != null) {
            voice.stop();
            voice = null;
        }
    }

    private void notifyCall() {
        final int s = callState;
        final String n = getCallPeerName();
        main.post(() -> {
            CallListener l = callListener;
            if (l != null) l.onCallStateChanged(s, n);
        });
    }

    // ---------------- Teardown ----------------

    public synchronized void stopAll() {
        hangUp();
        hosting = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {
        }
        serverSocket = null;
        try {
            if (wifiServerSocket != null) wifiServerSocket.close();
        } catch (IOException ignored) {
        }
        wifiServerSocket = null;
        if (wifi != null) {
            wifi.unregisterService();
            wifi.stopDiscovery();
            wifi.stopHotspot();
        }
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

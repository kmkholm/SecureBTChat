package com.drtawfik.securebtchat;

import java.text.DateFormat;
import java.util.Date;

public class ChatMessage {

    public enum Kind {TEXT, IMAGE, FILE, SYSTEM, VOICE}

    public final Kind kind;
    public final String sender;
    public final String text;      // message text, or file name for FILE/IMAGE/VOICE
    public final String filePath;  // local path of stored file (IMAGE/FILE/VOICE)
    public final long fileSize;
    public final String mime;
    public final boolean mine;
    public final long ts;          // local receive/send time (ordering, auto-delete)
    public final long originId;    // sender-side id, identical on every device ("delete for everyone")
    public final String time;

    // Delivery status for my own messages: 0 sent, 1 delivered, 2 read.
    public static final int STATUS_SENT = 0;
    public static final int STATUS_DELIVERED = 1;
    public static final int STATUS_READ = 2;
    public volatile int status = STATUS_SENT;

    public ChatMessage(Kind kind, String sender, String text, String filePath,
                       long fileSize, String mime, boolean mine, long ts, long originId) {
        this.kind = kind;
        this.sender = sender;
        this.text = text;
        this.filePath = filePath;
        this.fileSize = fileSize;
        this.mime = mime;
        this.mine = mine;
        this.ts = ts;
        this.originId = originId;
        this.time = DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(ts));
    }

    public static ChatMessage text(String sender, String text, boolean mine) {
        long now = System.currentTimeMillis();
        return new ChatMessage(Kind.TEXT, sender, text, null, 0, null, mine, now, now);
    }

    public static ChatMessage textIncoming(String sender, String text, long originId) {
        return new ChatMessage(Kind.TEXT, sender, text, null, 0, null, false,
                System.currentTimeMillis(), originId);
    }

    public static ChatMessage file(String sender, String fileName, String path,
                                   long size, String mime, boolean mine) {
        long now = System.currentTimeMillis();
        return new ChatMessage(kindForMime(mime), sender, fileName, path, size, mime, mine, now, now);
    }

    public static ChatMessage fileIncoming(String sender, String fileName, String path,
                                           long size, String mime, long originId) {
        return new ChatMessage(kindForMime(mime), sender, fileName, path, size, mime, false,
                System.currentTimeMillis(), originId);
    }

    public static ChatMessage system(String text) {
        long now = System.currentTimeMillis();
        return new ChatMessage(Kind.SYSTEM, "", text, null, 0, null, false, now, 0);
    }

    private static Kind kindForMime(String mime) {
        if (mime != null && mime.startsWith("image/")) return Kind.IMAGE;
        if (mime != null && mime.startsWith("audio/")) return Kind.VOICE;
        return Kind.FILE;
    }
}

package com.drtawfik.securebtchat;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Local conversation archive. Message contents (sender, text, file path,
 * conversation titles) are encrypted at rest via {@link StorageCrypto}.
 * One conversation per remote device address, plus "#room" for hosted groups.
 */
public class ChatStore extends SQLiteOpenHelper {

    public static final String ROOM_KEY = "#room";

    public static class Conv {
        public final String key;
        public final String title;
        public final long updated;

        Conv(String key, String title, long updated) {
            this.key = key;
            this.title = title;
            this.updated = updated;
        }
    }

    private static ChatStore instance;

    public static synchronized ChatStore get(Context c) {
        if (instance == null) instance = new ChatStore(c.getApplicationContext());
        return instance;
    }

    private ChatStore(Context c) {
        super(c, "chats.db", null, 2);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE conv(key TEXT PRIMARY KEY, title BLOB, updated INTEGER)");
        db.execSQL("CREATE TABLE msg(_id INTEGER PRIMARY KEY AUTOINCREMENT, conv TEXT, kind INTEGER," +
                " sender BLOB, body BLOB, path BLOB, mime TEXT, size INTEGER, mine INTEGER," +
                " ts INTEGER, origin INTEGER DEFAULT 0)");
        db.execSQL("CREATE INDEX idx_msg_conv ON msg(conv, ts)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
        if (oldV < 2) {
            db.execSQL("ALTER TABLE msg ADD COLUMN origin INTEGER DEFAULT 0");
        }
    }

    public synchronized void saveMessage(String convKey, String title, ChatMessage m) {
        if (convKey == null || m.kind == ChatMessage.Kind.SYSTEM) return;
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("conv", convKey);
        cv.put("kind", m.kind.ordinal());
        cv.put("sender", StorageCrypto.enc(m.sender));
        cv.put("body", StorageCrypto.enc(m.text));
        cv.put("path", StorageCrypto.enc(m.filePath));
        cv.put("mime", m.mime);
        cv.put("size", m.fileSize);
        cv.put("mine", m.mine ? 1 : 0);
        cv.put("ts", m.ts);
        cv.put("origin", m.originId);
        db.insert("msg", null, cv);

        ContentValues cc = new ContentValues();
        cc.put("key", convKey);
        cc.put("title", StorageCrypto.enc(title != null ? title : convKey));
        cc.put("updated", m.ts);
        db.insertWithOnConflict("conv", null, cc, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized void updateTitle(String convKey, String title) {
        if (convKey == null || title == null) return;
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cc = new ContentValues();
        cc.put("title", StorageCrypto.enc(title));
        db.update("conv", cc, "key=?", new String[]{convKey});
    }

    public synchronized List<Conv> getConversations() {
        List<Conv> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT key,title,updated FROM conv ORDER BY updated DESC", null)) {
            while (c.moveToNext()) {
                String title = StorageCrypto.dec(c.getBlob(1));
                out.add(new Conv(c.getString(0), title != null ? title : "?", c.getLong(2)));
            }
        }
        return out;
    }

    public synchronized List<ChatMessage> getMessages(String convKey) {
        List<ChatMessage> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT kind,sender,body,path,mime,size,mine,ts,origin FROM msg WHERE conv=? ORDER BY ts ASC",
                new String[]{convKey})) {
            while (c.moveToNext()) {
                ChatMessage.Kind kind = ChatMessage.Kind.values()[c.getInt(0)];
                String sender = StorageCrypto.dec(c.getBlob(1));
                String body = StorageCrypto.dec(c.getBlob(2));
                String path = StorageCrypto.dec(c.getBlob(3));
                out.add(new ChatMessage(kind,
                        sender != null ? sender : "?",
                        body != null ? body : "",
                        path, c.getLong(5), c.getString(4),
                        c.getInt(6) == 1, c.getLong(7), c.getLong(8)));
            }
        }
        return out;
    }

    public synchronized void deleteConversation(String convKey) {
        SQLiteDatabase db = getWritableDatabase();
        deleteAttachedFiles(db, "conv=?", new String[]{convKey});
        db.delete("msg", "conv=?", new String[]{convKey});
        db.delete("conv", "key=?", new String[]{convKey});
    }

    public synchronized void clearAll() {
        SQLiteDatabase db = getWritableDatabase();
        deleteAttachedFiles(db, null, null);
        db.delete("msg", null, null);
        db.delete("conv", null, null);
    }

    /** Delete a single message matched by conversation, timestamp and direction. */
    public synchronized void deleteMessage(String conv, long ts, boolean mine) {
        SQLiteDatabase db = getWritableDatabase();
        String[] args = {conv, String.valueOf(ts), mine ? "1" : "0"};
        deleteAttachedFiles(db, "conv=? AND ts=? AND mine=?", args);
        db.delete("msg", "conv=? AND ts=? AND mine=?", args);
    }

    /** "Delete for everyone" received from a peer: remove their message by origin id. */
    public synchronized void deleteIncomingByOrigin(String conv, long origin) {
        SQLiteDatabase db = getWritableDatabase();
        String[] args = {conv, String.valueOf(origin)};
        deleteAttachedFiles(db, "conv=? AND origin=? AND mine=0", args);
        db.delete("msg", "conv=? AND origin=? AND mine=0", args);
    }

    /** Auto-delete: remove messages (and their media files) older than cutoff. */
    public synchronized void purgeOlderThan(long cutoff) {
        SQLiteDatabase db = getWritableDatabase();
        deleteAttachedFiles(db, "ts<?", new String[]{String.valueOf(cutoff)});
        db.delete("msg", "ts<?", new String[]{String.valueOf(cutoff)});
        db.execSQL("DELETE FROM conv WHERE key NOT IN (SELECT DISTINCT conv FROM msg)");
    }

    private void deleteAttachedFiles(SQLiteDatabase db, String where, String[] args) {
        String sql = "SELECT path FROM msg" + (where != null ? " WHERE " + where : "");
        try (Cursor c = db.rawQuery(sql, args)) {
            while (c.moveToNext()) {
                String p = StorageCrypto.dec(c.getBlob(0));
                if (p != null) {
                    //noinspection ResultOfMethodCallIgnored
                    new java.io.File(p).delete();
                }
            }
        }
    }
}

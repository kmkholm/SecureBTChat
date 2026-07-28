package com.drtawfik.securebtchat;

import android.app.Application;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

public class App extends Application {

    public static final String PREFS = "settings";
    public static final String KEY_NAME = "display_name";
    public static final String KEY_THEME = "theme"; // system | light | dark
    public static final String KEY_SAVE_HISTORY = "save_history";
    public static final String KEY_AUTODELETE = "autodelete"; // off | 1h | 1d | 1w

    /** Delete stored messages older than the configured auto-delete window. */
    public static void purgeExpired(android.content.Context ctx) {
        long ttl = getAutoDeleteTtl(ctx);
        if (ttl <= 0) return;
        long cutoff = System.currentTimeMillis() - ttl;
        BluetoothChatService.get().purgeLive(cutoff);
        new Thread(() -> {
            try {
                ChatStore.get(ctx).purgeOlderThan(cutoff);
            } catch (Exception ignored) {
            }
        }, "purge").start();
    }

    /** Returns the auto-delete window in ms, or -1 when disabled. */
    public static long getAutoDeleteTtl(android.content.Context ctx) {
        String v = ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_AUTODELETE, "off");
        switch (v) {
            case "1m": return 60_000L;
            case "1h": return 3_600_000L;
            case "1d": return 86_400_000L;
            case "1w": return 604_800_000L;
            default: return -1;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        applyTheme(sp.getString(KEY_THEME, "system"));
        BluetoothChatService.get().init(this);
        String name = sp.getString(KEY_NAME, null);
        if (name != null) BluetoothChatService.get().setMyName(name);
        purgeExpired(this);
    }

    public static void applyTheme(String theme) {
        switch (theme) {
            case "light":
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
                break;
            case "dark":
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
                break;
            default:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        }
    }
}

package com.drtawfik.securebtchat;

import android.content.Context;
import android.content.SharedPreferences;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Passcode storage for the app lock and per-conversation locks.
 *
 * Passwords are never stored in clear — only a salted SHA-256 hash is kept,
 * so a stolen prefs file does not reveal the code. The app lock also gates
 * launch; per-conversation locks gate opening an archived chat.
 */
public final class LockManager {

    private static final String PREFS = "locks";
    private static final String APP_SALT = "app_salt";
    private static final String APP_HASH = "app_hash";
    private static final SecureRandom RNG = new SecureRandom();

    private static boolean appUnlockedThisSession = false;

    private LockManager() {
    }

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------------- App lock ----------------

    public static boolean isAppLockSet(Context c) {
        return p(c).contains(APP_HASH);
    }

    public static void setAppLock(Context c, String passcode) {
        String salt = newSalt();
        p(c).edit().putString(APP_SALT, salt).putString(APP_HASH, hash(passcode, salt)).apply();
        appUnlockedThisSession = true;
    }

    public static void clearAppLock(Context c) {
        p(c).edit().remove(APP_SALT).remove(APP_HASH).apply();
        appUnlockedThisSession = false;
    }

    public static boolean checkAppLock(Context c, String passcode) {
        String salt = p(c).getString(APP_SALT, null);
        String hash = p(c).getString(APP_HASH, null);
        if (salt == null || hash == null) return true;
        boolean ok = constantEquals(hash, hash(passcode, salt));
        if (ok) appUnlockedThisSession = true;
        return ok;
    }

    public static boolean needsUnlock(Context c) {
        return isAppLockSet(c) && !appUnlockedThisSession;
    }

    public static void markLocked() {
        appUnlockedThisSession = false;
    }

    // ---------------- Per-conversation lock ----------------

    public static boolean isConvLocked(Context c, String convKey) {
        return p(c).contains("conv_hash_" + convKey);
    }

    public static void setConvLock(Context c, String convKey, String password) {
        String salt = newSalt();
        p(c).edit()
                .putString("conv_salt_" + convKey, salt)
                .putString("conv_hash_" + convKey, hash(password, salt))
                .apply();
    }

    public static void clearConvLock(Context c, String convKey) {
        p(c).edit().remove("conv_salt_" + convKey).remove("conv_hash_" + convKey).apply();
    }

    public static boolean checkConvLock(Context c, String convKey, String password) {
        String salt = p(c).getString("conv_salt_" + convKey, null);
        String hash = p(c).getString("conv_hash_" + convKey, null);
        if (salt == null || hash == null) return true;
        return constantEquals(hash, hash(password, salt));
    }

    // ---------------- helpers ----------------

    private static String newSalt() {
        byte[] s = new byte[16];
        RNG.nextBytes(s);
        return toHex(s);
    }

    private static String hash(String pass, String salt) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            md.update(pass.getBytes(StandardCharsets.UTF_8));
            return toHex(md.digest());
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean constantEquals(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) return false;
        int diff = 0;
        for (int i = 0; i < a.length(); i++) diff |= a.charAt(i) ^ b.charAt(i);
        return diff == 0;
    }

    private static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(Character.forDigit((x >> 4) & 0xf, 16)).append(Character.forDigit(x & 0xf, 16));
        return sb.toString();
    }
}

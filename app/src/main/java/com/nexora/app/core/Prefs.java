package com.nexora.app.core;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Token is kept in EncryptedSharedPreferences (Android Keystore). UI prefs are plain. */
public final class Prefs {
    private static SharedPreferences secure;
    private static SharedPreferences plain;

    private Prefs() {}

    public static void init(Context ctx) {
        plain = ctx.getSharedPreferences("nexora_ui", Context.MODE_PRIVATE);
        try {
            MasterKey key = new MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build();
            secure = EncryptedSharedPreferences.create(ctx, "nexora_secure", key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
        } catch (Exception e) {
            // Keystore unavailable (rare, e.g. some emulators): fall back so the app still works.
            secure = ctx.getSharedPreferences("nexora_secure_fallback", Context.MODE_PRIVATE);
        }
    }

    public static String token() { return secure.getString("token", null); }

    public static JsonObject user() {
        String s = secure.getString("user", null);
        return s == null ? null : JsonParser.parseString(s).getAsJsonObject();
    }

    public static String role() {
        JsonObject u = user();
        return u == null ? "" : J.str(u, "role");
    }

    public static void saveSession(String token, JsonObject user) {
        secure.edit().putString("token", token).putString("user", user.toString()).apply();
    }

    public static void saveUser(JsonObject user) { secure.edit().putString("user", user.toString()).apply(); }

    public static void clearSession() { secure.edit().remove("token").remove("user").apply(); }

    /** Session secrets kept on the faculty phone so QR codes and checks work offline. */
    public static void saveSecret(String sessionId, String secret) { secure.edit().putString("secret_" + sessionId, secret).apply(); }

    public static String secret(String sessionId) { return secure.getString("secret_" + sessionId, null); }

    public static String theme() { return ThemeManager.normalize(plain.getString("theme", ThemeManager.HOLST)); }

    public static boolean isDark() { return plain != null && ThemeManager.MIDNIGHT.equals(theme()); }

    public static void setTheme(String t) { plain.edit().putString("theme", t).apply(); }

    /** Nexo's jelly colour (index into MascotView.COLORS). Sky blue until changed. */
    public static int mascotColor() {
        if (plain == null) return 0;
        int v = plain.getInt("nexo_tint", -1);
        return Math.max(0, v);
    }

    public static void setMascotColor(int i) { plain.edit().putInt("nexo_tint", i).apply(); }

    /** Whether Nexo wanders around the page when the user is idle. */
    public static boolean petRoams() { return plain == null || plain.getBoolean("nexo_roams", true); }

    public static void setPetRoams(boolean on) { plain.edit().putBoolean("nexo_roams", on).apply(); }
}

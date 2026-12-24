package com.nexora.app.core;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Time-window codes for one attendance session, all derived from the session's secret
 * with HMAC-SHA256. Only the faculty's phone knows the secret, so students cannot
 * predict or forge a code, and every code is tied to one time window.
 *
 *  - QR token   = HMAC(secret, "qr|"  + window)  (43 characters)
 *  - Short code = HMAC(secret, "code|"+ window)  (6 characters, for typing)
 *  - BLE proof  = HMAC(secret, "ble|" + window)  (first 4 bytes, broadcast over Bluetooth)
 *
 * Windows advance every interval. "Refresh QR now" adds an anchor so the next window
 * starts immediately; anchors are stored on the session so verification can map
 * any time back to its window.
 */
public final class QrCrypto {
    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private QrCrypto() {}

    public static String newSecret() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static byte[] hmac(String secret, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String token(String secret, long window) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hmac(secret, "qr|" + window));
    }

    public static String code(String secret, long window) {
        byte[] h = hmac(secret, "code|" + window);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) sb.append(CODE_CHARS.charAt((h[i] & 0xFF) % CODE_CHARS.length()));
        return sb.toString();
    }

    public static byte[] bleMac(String secret, long window) {
        byte[] h = hmac(secret, "ble|" + window);
        return new byte[]{h[0], h[1], h[2], h[3]};
    }

    public static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x & 0xFF));
        return sb.toString();
    }

    /** Window number in force at time {@code t}, given the session's anchors (each {w, at}) and interval. */
    public static long windowAt(List<Map<String, Object>> anchors, long intervalMs, long t) {
        long w = 0, at = 0;
        boolean found = false;
        for (Map<String, Object> a : anchors) {
            long aAt = ((Number) a.get("at")).longValue();
            if (aAt <= t && (!found || aAt >= at)) {
                at = aAt;
                w = ((Number) a.get("w")).longValue();
                found = true;
            }
        }
        if (!found) return -1;
        return w + (t - at) / intervalMs;
    }

    /** Start time of the window that is current at time {@code t}. */
    public static long windowStart(List<Map<String, Object>> anchors, long intervalMs, long t) {
        long at = 0;
        boolean found = false;
        for (Map<String, Object> a : anchors) {
            long aAt = ((Number) a.get("at")).longValue();
            if (aAt <= t && (!found || aAt >= at)) { at = aAt; found = true; }
        }
        return at + ((t - at) / intervalMs) * intervalMs;
    }

    /** Approximate Bluetooth signal strength (dBm) for a distance, at medium transmit power. */
    public static int rssiFor(int meters) {
        if (meters <= 0) return -127;
        if (meters <= 3) return -62;
        if (meters <= 5) return -70;
        if (meters <= 10) return -80;
        if (meters <= 15) return -86;
        return -91;
    }
}

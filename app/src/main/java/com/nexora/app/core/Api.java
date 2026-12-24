package com.nexora.app.core;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Single entry point the screens use for data. Every request is answered by {@link FirebaseBackend}
 * (Firebase Auth + Firestore with offline cache) on a background thread. Callbacks run on the main thread.
 */
public final class Api {
    public interface Ok { void run(JsonElement data); }
    public interface Fail { void run(ApiError error); }
    public interface TextOk { void run(String text); }

    public static final class ApiError {
        public final String message, code;
        public final int status;
        ApiError(String message, String code, int status) { this.message = message; this.code = code; this.status = status; }
    }

    private static FirebaseBackend backend;
    private static Runnable onUnauthorized;
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());

    private Api() {}

    public static void init(Context c, Runnable unauthorized) {
        onUnauthorized = unauthorized;
        worker.execute(() -> backend = new FirebaseBackend(c));
    }

    public static String baseUrl() { return "Firebase (syncs when online)"; }

    public static void get(String path, Ok ok, Fail fail) { get(path, Collections.emptyMap(), ok, fail); }

    public static void get(String path, Map<String, String> query, Ok ok, Fail fail) { run("GET", path, query, null, ok, fail); }

    public static void post(String path, JsonObject body, Ok ok, Fail fail) { run("POST", path, null, body, ok, fail); }

    public static void put(String path, JsonObject body, Ok ok, Fail fail) { run("PUT", path, null, body, ok, fail); }

    public static void delete(String path, Ok ok, Fail fail) { run("DELETE", path, null, null, ok, fail); }

    public static Map<String, String> q(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int n = 0; n + 1 < kv.length; n += 2) if (kv[n + 1] != null) m.put(kv[n], kv[n + 1]);
        return m;
    }

    public static void text(String path, TextOk ok, Fail fail) {
        String token = Prefs.token();
        worker.execute(() -> {
            try {
                String t = backend.text(path, token);
                main.post(() -> ok.run(t));
            } catch (Throwable e) {
                ApiError err = toError(e);
                main.post(() -> fail.run(err));
            }
        });
    }

    private static void run(String method, String path, Map<String, String> query, JsonObject body, Ok ok, Fail fail) {
        String token = Prefs.token();
        worker.execute(() -> {
            try {
                JsonElement data = backend.handle(method, path, query, body, token);
                main.post(() -> {
                    try {
                        ok.run(data);
                    } catch (Throwable t) {
                        Log.e("NEXORA", "Screen error for " + path, t);
                        fail.run(new ApiError("Screen error (" + path + "): " + t.getClass().getSimpleName() + ": " + t.getMessage(), "UI", 0));
                    }
                });
            } catch (Throwable e) {
                ApiError err = toError(e);
                main.post(() -> {
                    if (err.status == 401 && !"INVALID_CREDENTIALS".equals(err.code) && onUnauthorized != null) onUnauthorized.run();
                    fail.run(err);
                });
            }
        });
    }

    private static ApiError toError(Throwable e) {
        if (e instanceof FirebaseBackend.Err) {
            FirebaseBackend.Err x = (FirebaseBackend.Err) e;
            return new ApiError(x.getMessage(), x.code, x.status);
        }
        Log.e("NEXORA", "Unexpected error", e);
        return new ApiError("Something went wrong: " + e.getMessage(), "INTERNAL", 500);
    }
}

package com.nexora.app.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/** Null-safe helpers for reading the API's JSON. */
public final class J {
    private J() {}

    public static boolean has(JsonObject o, String k) { return o != null && o.has(k) && !o.get(k).isJsonNull(); }

    public static String str(JsonObject o, String k) { return has(o, k) ? (o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : o.get(k).toString()) : ""; }

    public static String strOr(JsonObject o, String k, String def) { return has(o, k) ? str(o, k) : def; }

    public static int i(JsonObject o, String k) { return has(o, k) ? o.get(k).getAsInt() : 0; }

    public static Double d(JsonObject o, String k) { return has(o, k) ? o.get(k).getAsDouble() : null; }

    public static boolean b(JsonObject o, String k) { return has(o, k) && o.get(k).getAsBoolean(); }

    public static JsonObject o(JsonObject o, String k) { return has(o, k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : null; }

    public static JsonArray a(JsonObject o, String k) { return has(o, k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray(); }

    public static List<JsonObject> list(JsonElement e) {
        List<JsonObject> out = new ArrayList<>();
        if (e != null && e.isJsonArray()) for (JsonElement x : e.getAsJsonArray()) if (x.isJsonObject()) out.add(x.getAsJsonObject());
        return out;
    }

    public static List<JsonObject> list(JsonObject o, String k) { return list(has(o, k) ? o.get(k) : null); }

    /** Small builder: J.obj("a", 1, "b", "x") */
    public static JsonObject obj(Object... kv) {
        JsonObject o = new JsonObject();
        for (int n = 0; n + 1 < kv.length; n += 2) {
            String k = (String) kv[n];
            Object v = kv[n + 1];
            if (v == null) continue;
            if (v instanceof Number) o.addProperty(k, (Number) v);
            else if (v instanceof Boolean) o.addProperty(k, (Boolean) v);
            else if (v instanceof JsonElement) o.add(k, (JsonElement) v);
            else o.addProperty(k, v.toString());
        }
        return o;
    }
}

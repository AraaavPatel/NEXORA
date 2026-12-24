package com.nexora.app.ble;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.google.gson.JsonObject;

import java.util.Collections;

/**
 * Student side: listens for the faculty's NEXORA beacon and remembers the strongest
 * recent reading (signal strength, window and proof). The reading is attached to the scan
 * so the faculty phone can check the student was close by.
 */
public final class BleProximity {
    public interface Result { void run(JsonObject reading, String problem); }

    private BluetoothLeScanner scanner;
    private ScanCallback callback;
    private JsonObject best;
    private long bestAt;

    @SuppressLint("MissingPermission")
    public String start(Context c) {
        String problem = BleSupport.problem(c);
        if (problem != null) return problem;
        BluetoothAdapter adapter = BleSupport.adapter(c);
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) return "Bluetooth scanning is not available.";
        ScanFilter filter = new ScanFilter.Builder()
                .setManufacturerData(BleSupport.COMPANY_ID, new byte[]{'N', 'X'}, new byte[]{(byte) 0xFF, (byte) 0xFF})
                .build();
        ScanSettings settings = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
        callback = new ScanCallback() {
            @Override public void onScanResult(int type, ScanResult r) { consume(r); }
        };
        try {
            scanner.startScan(Collections.singletonList(filter), settings, callback);
        } catch (SecurityException e) {
            return "Allow Bluetooth and Location permissions for NEXORA.";
        }
        return null;
    }

    private synchronized void consume(ScanResult r) {
        ScanRecord rec = r.getScanRecord();
        if (rec == null) return;
        byte[] d = rec.getManufacturerSpecificData(BleSupport.COMPANY_ID);
        if (d == null || d.length < 8 || d[0] != 'N' || d[1] != 'X') return;
        long window = ((d[2] & 0xFF) << 8) | (d[3] & 0xFF);
        StringBuilder mac = new StringBuilder();
        for (int i = 4; i < 8; i++) mac.append(String.format("%02x", d[i] & 0xFF));
        long nowMs = SystemClock.elapsedRealtime();
        int rssi = r.getRssi();
        boolean stale = best == null || nowMs - bestAt > 6000;
        if (stale || rssi >= best.get("rssi").getAsInt() || window > best.get("window").getAsLong()) {
            JsonObject o = new JsonObject();
            o.addProperty("rssi", rssi);
            o.addProperty("window", window);
            o.addProperty("mac", mac.toString());
            best = o;
            bestAt = nowMs;
        }
    }

    /** Strongest reading heard in the last {@code maxAgeMs} milliseconds, or null. */
    public synchronized JsonObject latest(long maxAgeMs) {
        if (best == null || SystemClock.elapsedRealtime() - bestAt > maxAgeMs) return null;
        return best.deepCopy();
    }

    @SuppressLint("MissingPermission")
    public void stop() {
        if (scanner != null && callback != null) {
            try { scanner.stopScan(callback); } catch (Exception ignored) {}
        }
        scanner = null;
        callback = null;
    }

    /** Listens for up to {@code ms} milliseconds (stops early once a reading arrives) and reports the best reading. */
    public static void scanFor(Context c, long ms, Result result) {
        BleProximity p = new BleProximity();
        String problem = p.start(c);
        if (problem != null) { result.run(null, problem); return; }
        Handler h = new Handler(Looper.getMainLooper());
        long until = SystemClock.elapsedRealtime() + ms;
        h.postDelayed(new Runnable() {
            @Override public void run() {
                JsonObject r = p.latest(ms);
                if (r != null && SystemClock.elapsedRealtime() > until - ms + 2000 || SystemClock.elapsedRealtime() >= until) {
                    p.stop();
                    result.run(r, r == null ? "Your faculty's Bluetooth signal was not found nearby." : null);
                } else {
                    h.postDelayed(this, 300);
                }
            }
        }, 300);
    }
}

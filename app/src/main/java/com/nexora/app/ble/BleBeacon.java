package com.nexora.app.ble;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Context;

/**
 * Faculty side: broadcasts a short Bluetooth LE signal during attendance.
 * Payload (8 bytes): 'N' 'X', window (2 bytes), and a 4-byte proof derived from the session secret.
 * The proof changes with every QR window, so a recorded signal can't be replayed later.
 */
public final class BleBeacon {
    public interface Status { void run(String message, boolean ok); }

    private BluetoothLeAdvertiser advertiser;
    private AdvertiseCallback callback;
    private long window = -1;

    @SuppressLint("MissingPermission")
    public void update(Context c, long newWindow, String macHex, Status status) {
        if (newWindow == window) return;
        String problem = BleSupport.problem(c);
        if (problem != null) { status.run(problem, false); return; }
        BluetoothAdapter adapter = BleSupport.adapter(c);
        if (!adapter.isMultipleAdvertisementSupported() || adapter.getBluetoothLeAdvertiser() == null) {
            status.run("This phone can't broadcast Bluetooth. Students won't pass the distance check; set range to Off.", false);
            return;
        }
        stop();
        advertiser = adapter.getBluetoothLeAdvertiser();
        byte[] data = new byte[8];
        data[0] = 'N';
        data[1] = 'X';
        data[2] = (byte) ((newWindow >> 8) & 0xFF);
        data[3] = (byte) (newWindow & 0xFF);
        for (int i = 0; i < 4; i++) data[4 + i] = (byte) Integer.parseInt(macHex.substring(i * 2, i * 2 + 2), 16);

        AdvertiseSettings settings = new AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
                .setConnectable(false)
                .setTimeout(0)
                .build();
        AdvertiseData ad = new AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .setIncludeTxPowerLevel(false)
                .addManufacturerData(BleSupport.COMPANY_ID, data)
                .build();
        callback = new AdvertiseCallback() {
            @Override public void onStartSuccess(AdvertiseSettings s) { status.run("Bluetooth on: students must be near this phone.", true); }
            @Override public void onStartFailure(int errorCode) { status.run("Bluetooth broadcast failed (code " + errorCode + ").", false); }
        };
        window = newWindow;
        try {
            advertiser.startAdvertising(settings, ad, callback);
        } catch (SecurityException e) {
            status.run("Allow Bluetooth permissions for NEXORA.", false);
        }
    }

    @SuppressLint("MissingPermission")
    public void stop() {
        if (advertiser != null && callback != null) {
            try { advertiser.stopAdvertising(callback); } catch (Exception ignored) {}
        }
        advertiser = null;
        callback = null;
        window = -1;
    }
}

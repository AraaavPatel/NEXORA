package com.nexora.app.ble;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

/** Permission and on/off checks shared by the faculty beacon and the student scanner. */
public final class BleSupport {
    /** 0xFFFF is the Bluetooth SIG id reserved for testing; NEXORA uses it with an "NX" prefix. */
    public static final int COMPANY_ID = 0xFFFF;

    private BleSupport() {}

    public static String[] permissions() {
        List<String> p = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            p.add(Manifest.permission.BLUETOOTH_SCAN);
            p.add(Manifest.permission.BLUETOOTH_ADVERTISE);
            p.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        p.add(Manifest.permission.ACCESS_FINE_LOCATION);
        return p.toArray(new String[0]);
    }

    public static boolean hasPermissions(Context c) {
        for (String p : permissions()) {
            if (ContextCompat.checkSelfPermission(c, p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    public static BluetoothAdapter adapter(Context c) {
        BluetoothManager m = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    /** Returns a message describing what's missing, or null if Bluetooth proximity can work. */
    public static String problem(Context c) {
        BluetoothAdapter a = adapter(c);
        if (a == null) return "This phone has no Bluetooth.";
        if (!hasPermissions(c)) return "Allow Bluetooth and Location permissions for NEXORA.";
        if (!a.isEnabled()) return "Turn on Bluetooth.";
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm != null && !lm.isLocationEnabled()) return "Turn on Location (Android needs it for Bluetooth scanning).";
        return null;
    }
}

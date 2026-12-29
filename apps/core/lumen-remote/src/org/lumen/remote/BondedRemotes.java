// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.input.InputManager;
import android.util.Log;
import android.view.InputDevice;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which bonded device is the remote, and do its keys reach Android? A remote is a bond with a name of the table (RemoteMatch), an address
 * that was bonded here earlier, or a bond whose input device is up with the HID ids of a table remote (then remembered: it stays the remote
 * while it sleeps). So the remote in use is found whatever name it advertises, next to an old bond of a remote that is gone. Any thread.
 */
final class BondedRemotes {
    private static final String TAG = RemotePairing.TAG;
    /** The settings of the module. */
    static final String PREFS = "lumen_remote";
    private static final String KEY_BONDED = "bonded_addrs";

    private final Context app;
    private final Map<String, Integer> battery = new HashMap<>();

    BondedRemotes(Context app) { this.app = app; }

    /** The remotes among the bonded devices. */
    List<BluetoothDevice> bonded(BluetoothAdapter a) {
        List<BluetoothDevice> out = new ArrayList<>();
        try {
            Set<BluetoothDevice> all = a.getBondedDevices();
            if (all != null) for (BluetoothDevice d : all) if (isRemote(d)) out.add(d);
        } catch (Throwable t) {
            Log.w(TAG, "bonded devices: " + t);
        }
        return out;
    }

    static boolean linked(BluetoothDevice d) {
        try {
            return d.isConnected();
        } catch (Throwable t) {
            return false;
        }
    }

    /** The link of {@code d} is encrypted, so the keys of both sides fit. True when Android does not say: nobody loses a bond for that. */
    static boolean encrypted(BluetoothDevice d) {
        try {
            return d.isEncrypted();
        } catch (Throwable t) {
            return true;
        }
    }

    static boolean anyLinked(List<BluetoothDevice> remotes) {
        boolean any = false;
        for (BluetoothDevice d : remotes) any |= linked(d);
        return any;
    }

    /** The bonded remote that has its link and its HID input device up, null while there is none. */
    BluetoothDevice inUse(BluetoothAdapter a) {
        for (BluetoothDevice d : bonded(a)) if (linked(d) && inputUp(d.getAddress(), name(d))) return d;
        return null;
    }

    static String name(BluetoothDevice d) {
        try {
            return d.getName();
        } catch (Throwable t) {
            return null;
        }
    }

    boolean isRemote(BluetoothDevice d) {
        if (RemoteMatch.isRemoteName(name(d))) return true;
        String addr;
        try {
            addr = d.getAddress();
        } catch (Throwable t) {
            return false;
        }
        if (known(addr)) return true;
        if (!remoteInput(addr)) return false;
        Log.i(TAG, "bonded " + addr + ": its input device has a remote's HID ids, tracked as a remote");
        remember(addr);
        return true;
    }

    // ------------------------------------------------------------------ the addresses bonded here

    private Set<String> addresses() { return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_BONDED, new HashSet<>()); }

    /** An address we bonded (or re-paired) earlier. */
    boolean known(String addr) {
        try {
            return addresses().contains(addr);
        } catch (Throwable t) {
            return false;
        }
    }

    boolean knowsAny() { return !addresses().isEmpty(); }

    void remember(String addr) {
        try {
            Set<String> s = new HashSet<>(addresses());
            if (s.add(addr)) app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY_BONDED, s).apply();
        } catch (Throwable t) {
            Log.w(TAG, "prefs: " + t);
        }
    }

    // ------------------------------------------------------------------ input devices and battery

    /**
     * The remote's keys reach Android: an input device with its Bluetooth address exists
     * (InputDevice.getBluetoothAddress, hidden, needs android.permission.BLUETOOTH). Otherwise an
     * external one with an XGIMI remote vendor id or with the remote's Bluetooth name counts, also when
     * it reports another address (an LE remote's input device may carry another form of its address
     * than BluetoothDevice.getAddress; such a device can only exist while an XGIMI remote's HID is up,
     * so a mismatch must not make a working remote look lost).
     */
    private boolean inputUp(String addr, String btName) {
        boolean byIdentity = false;
        for (InputDevice dev : inputs()) {
            if (addr.equalsIgnoreCase(address(dev))) return true;
            if (RemoteMatch.isRemoteVendor(dev.getVendorId()) || RemoteMatch.isInputOf(dev.getName(), btName)) {
                byIdentity = true;
            }
        }
        return byIdentity;
    }

    /** An external input device of this Bluetooth address with the HID ids of a table remote is up. */
    private boolean remoteInput(String addr) {
        for (InputDevice dev : inputs()) {
            if (addr != null && addr.equalsIgnoreCase(address(dev)) && RemoteMatch.isRemoteHid(dev.getVendorId(), dev.getProductId())) return true;
        }
        return false;
    }

    private static String address(InputDevice dev) {
        try {
            return dev.getBluetoothAddress();
        } catch (Throwable t) {
            return null;
        }
    }

    private List<InputDevice> inputs() {
        List<InputDevice> out = new ArrayList<>();
        try {
            InputManager im = app.getSystemService(InputManager.class);
            if (im == null) return out;
            for (int id : im.getInputDeviceIds()) {
                InputDevice dev = im.getInputDevice(id);
                if (dev != null && dev.isExternal()) out.add(dev);
            }
        } catch (Throwable t) {
            Log.w(TAG, "input devices: " + t);
        }
        return out;
    }

    void battery(String addr, int level) {
        synchronized (battery) { battery.put(addr, level); }
    }

    // ------------------------------------------------------------------ what the others see

    /** Fills in the bonded remotes: how many, the one that is usable with its battery, else the name of one. {@code repair}: the address that is paired again. */
    void tell(RemoteState st, BluetoothAdapter a, String repair) {
        for (BluetoothDevice d : bonded(a)) {
            st.bonded++;
            String addr = d.getAddress(), n = name(d);
            if (linked(d) && inputUp(addr, n)) {
                st.connected = true;
                if (n != null) st.name = n;
                synchronized (battery) {
                    Integer b = battery.get(addr);
                    if (b != null) st.battery = b;
                }
            } else if (st.name.isEmpty() && n != null && !st.connected) {
                st.name = n;
            }
            if (st.pairing && st.found.isEmpty() && n != null && addr.equals(repair)) st.found = n;
        }
    }
}

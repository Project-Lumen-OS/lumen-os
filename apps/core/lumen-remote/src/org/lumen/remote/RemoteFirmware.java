// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.projector.SafeHandler;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The firmware string of a remote ("B940D_CY06_CY_V1.0.3"), which names its kind. It is read over Bluetooth as the stock does: the firmware
 * revision of the service Device Information, and its software revision where the first one names no remote of the table. A remote is asked
 * once, while it is awake, and what it said is kept until its bond goes. One that does not answer is asked again when it comes back, at most
 * {@value #TRIES} times in the life of the process. On the thread of the pairing, but for {@link #inUse}.
 */
final class RemoteFirmware {
    private static final String TAG = RemotePairing.TAG;
    private static final UUID INFORMATION = standard(0x180A), FIRMWARE = standard(0x2A26), SOFTWARE = standard(0x2A28);
    static final int TRIES = 3;
    /** The link is up already, so an answer takes a second or two. */
    static final long ANSWER_MS = 15_000;

    /** The setting with the string of the remote at an address. */
    private static final String KEY = "firmware ";
    /** The address of the remote that was used last. */
    private static final String KEY_IN_USE = "in_use";

    private final Context app;
    private final SafeHandler h;
    private final Map<String, Integer> tries = new HashMap<>();
    /** The question that is open, one at a time. */
    private Question open;

    RemoteFirmware(Context app, SafeHandler h) {
        this.app = app;
        this.h = h;
    }

    /** What the remote used last said of itself, null while nobody knows. Any thread. */
    static String inUse(Context c) {
        SharedPreferences p = store(c.getApplicationContext());
        return p.getString(KEY + p.getString(KEY_IN_USE, ""), null);
    }

    /** The keys of {@code d} reach Android: it is the remote in use, and it is awake to be asked. */
    void used(BluetoothDevice d) {
        SharedPreferences p = store(app);
        String addr = d.getAddress();
        if (!addr.equals(p.getString(KEY_IN_USE, ""))) p.edit().putString(KEY_IN_USE, addr).apply();
        if (open != null || p.contains(KEY + addr) || tries.getOrDefault(addr, 0) >= TRIES) return;
        tries.merge(addr, 1, Integer::sum);
        open = new Question(addr);
        open.ask(d);
    }

    /** The bond of this remote is gone. */
    void forget(String addr) {
        if (open != null && open.addr.equals(addr)) open.end("the bond is gone");
        tries.remove(addr);
        store(app).edit().remove(KEY + addr).apply();
    }

    private static SharedPreferences store(Context c) { return c.getSharedPreferences(BondedRemotes.PREFS, Context.MODE_PRIVATE); }

    private static UUID standard(int id) { return UUID.fromString(String.format(java.util.Locale.ROOT, "%08x-0000-1000-8000-00805f9b34fb", id)); }

    /** The text of a revision, null when it has none that can be read. */
    static String text(byte[] value) {
        if (value == null) return null;
        String s = new String(value, StandardCharsets.UTF_8).replace("\0", "").trim();
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) < ' ' || s.charAt(i) > '~') return null;
        return s.isEmpty() ? null : s;
    }

    /** One connection to a remote. Every way out goes through {@link #end}, which closes it. */
    private final class Question extends BluetoothGattCallback {
        final String addr;
        private final Runnable late = () -> end("no answer");
        private BluetoothGatt gatt;
        private String firmware;

        Question(String addr) { this.addr = addr; }

        void ask(BluetoothDevice d) {
            h.postDelayed(late, ANSWER_MS);
            try {
                gatt = d.connectGatt(app, false, this, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, h);
            } catch (RuntimeException e) {
                Log.w(TAG, "firmware of " + addr + ": " + e);
            }
            if (gatt == null) end("no connection");
        }

        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
            if (open != this) return;
            if (state != BluetoothGatt.STATE_CONNECTED) end("the link went, status " + status);
            else if (!g.discoverServices()) end("no services");
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int status) { if (open == this) read(g, FIRMWARE); }

        @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic from, byte[] value, int status) {
            if (open != this) return;
            String said = status == BluetoothGatt.GATT_SUCCESS ? text(value) : null;
            if (FIRMWARE.equals(from.getUuid())) {
                firmware = said;
                if (said == null || !FocusGuide.knows(said)) read(g, SOFTWARE);
                else know(said);
            } else {
                know(said != null && (firmware == null || FocusGuide.knows(said)) ? said : firmware);
            }
        }

        /** Asks for a revision. A remote that has no such one has said all that it can. */
        private void read(BluetoothGatt g, UUID revision) {
            BluetoothGattService s = g.getService(INFORMATION);
            BluetoothGattCharacteristic c = s == null ? null : s.getCharacteristic(revision);
            if (c != null && g.readCharacteristic(c)) return;
            if (FIRMWARE.equals(revision)) read(g, SOFTWARE);
            else know(firmware);
        }

        private void know(String said) {
            if (said != null) store(app).edit().putString(KEY + addr, said).apply();
            end(said == null ? "it does not say" : said);
        }

        private void end(String how) {
            h.removeCallbacks(late);
            if (open == this) open = null;
            Log.i(TAG, "firmware of " + addr + ": " + how);
            try {
                if (gatt != null) gatt.close();
            } catch (RuntimeException e) {
                Log.w(TAG, "firmware of " + addr + ", closing: " + e);
            }
        }
    }
}

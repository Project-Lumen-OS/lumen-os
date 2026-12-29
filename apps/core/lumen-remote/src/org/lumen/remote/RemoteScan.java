// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.SafeHandler;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * The radio of the pairing: ONE long-running LE scan while a pairing window is open, so a remote put into pairing mode is seen within about a
 * second and bonded within ~3 s. It is started once per window and only restarted when its mode changes, after a bond attempt, after a
 * failure or every 25 min (Android moves a regular scan that runs longer than 30 min to opportunistic). Starts are at least 7 s apart
 * (Android throttles more than 5 starts per 30 s). The scan has no ScanFilter: ScanFilter cannot match a name prefix and the remote's
 * advertisement is not verified to carry the HID UUID 0x1812. Instead the callback, on a binder thread, posts only what
 * {@link RemoteMatch#worthPosting} keeps (an XGIMI or table name, the XGIMI company data, the HID service).
 *
 * On the thread of the pairing, but for the callback and {@link #on}.
 */
final class RemoteScan {
    private static final String TAG = RemotePairing.TAG;
    private static final ParcelUuid HID = ParcelUuid.fromString(RemoteMatch.HID_UUID);
    private static final long REFRESH_MS = 25 * 60_000;
    private static final long RETRY_MS = 30_000;
    private static final long MIN_START_GAP_MS = 7_000;
    /** No scan. */
    private static final int NONE = -1;

    private final SafeHandler h;
    private final Bluetooth bluetooth;
    private final BooleanSupplier wide;
    private final Consumer<ScanResult> seen;
    private final LongConsumer again;
    private final Set<String> known = new HashSet<>();
    private volatile boolean on;
    private int mode = NONE;
    private long startedAt, lastStart;

    /**
     * @param wide  the user opened the window, so more advertisements matter; asked on a binder thread
     * @param seen  takes an advertisement that is worth a look, on the thread of the pairing
     * @param again the scan has failed: whoever wants one looks again after so many ms
     */
    RemoteScan(SafeHandler h, Bluetooth bluetooth, BooleanSupplier wide, Consumer<ScanResult> seen, LongConsumer again) {
        this.h = h;
        this.bluetooth = bluetooth;
        this.wide = wide;
        this.seen = seen;
        this.again = again;
    }

    /** Any thread. */
    boolean on() { return on; }

    /** A waking remote is seen at once, not only some seconds later. */
    boolean fast() { return mode == PairingWindow.LOW_LATENCY; }

    /** The running scan has another mode than {@code want}, or runs too long for Android. */
    boolean outdated(int want, long now) {
        if (!on || (mode == want && now - startedAt < REFRESH_MS)) return false;
        Log.i(TAG, mode != want ? "scan mode " + mode + " -> " + want : "refreshing the long-running scan");
        return true;
    }

    /** Starts it unless it runs. 0 when it does, else the time after which to try again. */
    long start(BluetoothAdapter a, int want, long now) {
        if (on) return 0;
        long gap = now - lastStart;
        if (lastStart != 0 && gap < MIN_START_GAP_MS) return MIN_START_GAP_MS - gap;
        BluetoothLeScanner s = a.getBluetoothLeScanner();
        if (s == null) {
            Log.w(TAG, "no LE scanner");
            return RETRY_MS;
        }
        try {
            ScanSettings settings = new ScanSettings.Builder()
                    .setScanMode(want)
                    .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                    .setReportDelay(0)
                    .build();
            known.clear();
            on = true;             // before startScan: the callback asks for it
            s.startScan(null, settings, callback);
            mode = want;
            lastStart = startedAt = now;
            Log.i(TAG, "continuous scan started mode=" + want);
            return 0;
        } catch (RuntimeException e) {
            Log.w(TAG, "startScan: " + e);
            on = false;
            mode = NONE;
            return RETRY_MS;
        }
    }

    void stop() {
        if (!on) return;
        on = false;
        mode = NONE;
        try {
            BluetoothAdapter a = bluetooth.adapter();
            BluetoothLeScanner s = a == null ? null : a.getBluetoothLeScanner();
            if (s != null) s.stopScan(callback);
            Log.i(TAG, "scan stopped after " + (SystemClock.elapsedRealtime() - startedAt) / 1000 + " s");
        } catch (RuntimeException e) {
            Log.w(TAG, "stopScan: " + e);
        }
    }

    /** True once per address and scan. */
    boolean first(String addr) { return known.add(addr); }

    private final ScanCallback callback = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) { offer(r); }

        @Override public void onBatchScanResults(List<ScanResult> rs) { if (rs != null) rs.forEach(RemoteScan.this::offer); }

        @Override public void onScanFailed(int err) {
            Log.w(TAG, "scan failed " + err);
            if (err == SCAN_FAILED_ALREADY_STARTED) return;   // our callback is still scanning
            h.post(() -> {
                on = false;
                mode = NONE;
                again.accept(RETRY_MS);
            });
        }
    };

    /** Binder thread, for every advertisement of every device nearby, so it asks nobody (no BluetoothDevice.getName()). */
    private void offer(ScanResult r) {
        if (r == null || !on || !r.isConnectable()) return;
        ScanRecord rec = r.getScanRecord();
        if (rec != null && RemoteMatch.worthPosting(advert(r, rec.getDeviceName()), wide.getAsBoolean())) h.post(() -> seen.accept(r));
    }

    /** The advertisement as RemoteMatch reads it; name = the advertised one or the cached device name. */
    static RemoteAdvert advert(ScanResult r, String name) {
        ScanRecord rec = r.getScanRecord();
        int flags = rec != null ? rec.getAdvertiseFlags() : -1;
        List<ParcelUuid> uuids = rec != null ? rec.getServiceUuids() : null;
        byte[] xgimi = rec != null ? rec.getManufacturerSpecificData(RemoteMatch.ADV_COMPANY) : null;
        boolean held = rec != null && RemoteMatch.held(rec.getBytes(), rec.getDeviceName());
        return new RemoteAdvert(name, r.isConnectable(), flags, uuids != null && uuids.contains(HID), xgimi, held, r.getRssi());
    }
}

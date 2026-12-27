// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.content.res.AssetFileDescriptor;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.ServiceManager;
import android.os.UpdateEngine;
import android.os.UpdateEngineCallback;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The system update_engine (already running on this image; it writes the inactive slot as a Virtual
 * A/B compressed snapshot and copies the static firmware set listed in ro.product.ab_ota_partitions
 * unchanged; the image's last copy, ro.lumen.ota.last_copy, is copied by Finish before {@link #switchSlot}).
 * One binding at a time; callbacks arrive on a private thread. When update_engine dies, init starts it again and it knows nothing of
 * the install any more: what it said is forgotten here ({@link #life}), and the next call binds to the new one.
 */
public final class Engine {
    public interface Listener {
        void onStatus(int status, float percent);
        void onComplete(int errorCode);
    }

    /** The name that UpdateEngine asks Android's list of services for. */
    private static final String SERVICE = "android.os.UpdateEngineService";
    private static Engine sInstance;

    private final HandlerThread thread = new HandlerThread("update_engine_cb");
    private final Handler handler;
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile CountDownLatch firstStatus = new CountDownLatch(1);
    private UpdateEngine ue;
    private volatile int status = -1, life;

    private Engine() {
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    public static synchronized Engine get() {
        if (sInstance == null) sInstance = new Engine();
        return sInstance;
    }

    public void addListener(Listener l) { listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

    /** Bind once. @return false if update_engine is not reachable. */
    public synchronized boolean bind() {
        if (ue != null) return true;
        try {
            UpdateEngine e = new UpdateEngine();
            int mine = life;
            IBinder service = ServiceManager.getService(SERVICE);
            if (service != null) service.linkToDeath(this::died, 0);
            boolean ok = e.bind(new UpdateEngineCallback() {
                @Override
                public void onStatusUpdate(int s, float p) {
                    if (!says(mine, s)) return;
                    for (Listener l : listeners) l.onStatus(s, p);
                }

                @Override
                public void onPayloadApplicationComplete(int code) {
                    boolean late = mine != life;
                    Log.i(Ota.TAG, "update_engine complete: " + code + (late ? ", said before its death: not counted" : ""));
                    if (late) return;
                    for (Listener l : listeners) l.onComplete(code);
                }
            }, handler);
            if (!ok) {
                Log.w(Ota.TAG, "UpdateEngine.bind returned false");
                return false;
            }
            ue = e;
            return true;
        } catch (Throwable t) {
            Log.w(Ota.TAG, "update_engine not available", t);
            return false;
        }
    }

    /** Whether {@code s} is from the update_engine that runs. What the one before it said last can come after its death, and it is not true of the new one: also not that an install has ended. */
    private synchronized boolean says(int itsLife, int s) {
        if (itsLife != life) return false;
        status = s;
        firstStatus.countDown();
        return true;
    }

    /** update_engine died. Nobody hears the end of an install that it was writing. */
    void died() {
        Log.w(Ota.TAG, "update_engine died (status " + status + ")");
        synchronized (this) {
            ue = null;
            status = -1;
            firstStatus = new CountDownLatch(1);
            life++;
        }
    }

    /** Another number after each death of update_engine: what was asked for before it is not under way any more. */
    int life() { return life; }

    /** Current status (binds and waits up to 3 s for the first callback); -1 if unknown. */
    public int status() {
        if (!bind()) return -1;
        try {
            firstStatus.await(3, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        return status;
    }

    /** update_engine holds a finished update that waits for the restart. */
    public static boolean isNeedReboot() { return get().status() == Ota.UE_NEED_REBOOT; }

    /** @param lastCopy the image copies its last copy itself: no slot switch at the end of the install (Finish) */
    static String[] headers(UpdateManifest.Pkg p, boolean lastCopy) {
        List<String> h = new ArrayList<>();
        for (String s : p.properties) {
            if (s.matches("(FILE_HASH|FILE_SIZE|METADATA_HASH|METADATA_SIZE)=.*")) h.add(s);
        }
        h.add(ApplyEnd.switchHeader(lastCopy));
        return h.toArray(new String[0]);
    }

    /** Payload metadata signature check (by path, read by update_engine). */
    public boolean verifyMetadata(File meta) {
        try {
            return bind() && ue.verifyPayloadMetadata(meta.getAbsolutePath());
        } catch (Throwable t) {
            Log.w(Ota.TAG, "verifyPayloadMetadata failed", t);
            return false;
        }
    }

    /** @return 0 if the snapshot space is available, else the bytes still needed (or -1 on error). */
    public long allocateSpace(File meta, UpdateManifest.Pkg p) {
        try {
            if (!bind()) return -1;
            UpdateEngine.AllocateSpaceResult r = ue.allocateSpace(meta.getAbsolutePath(), headers(p, Ota.lastCopy()));
            int code = r.getErrorCode();
            if (code == Ota.ERR_SUCCESS) return 0;
            Log.w(Ota.TAG, "allocateSpace: code " + code + ", needs " + r.getFreeSpaceRequired());
            return code == Ota.ERR_NOT_ENOUGH_SPACE ? Math.max(1, r.getFreeSpaceRequired()) : -1;
        } catch (Throwable t) {
            Log.w(Ota.TAG, "allocateSpace failed", t);
            return -1;
        }
    }

    /**
     * Start writing the inactive slot from the payload inside zip (by file descriptor). lastCopy: without the slot switch
     * at the end (update_engine ends with 52, Finish copies the last copy, then {@link #switchSlot}).
     */
    public void apply(File zip, UpdateManifest.Pkg p, boolean lastCopy) throws IOException {
        if (!bind()) throw new IOException("update_engine not available");
        ParcelFileDescriptor pfd = ParcelFileDescriptor.open(zip, ParcelFileDescriptor.MODE_READ_ONLY);
        try (AssetFileDescriptor afd = new AssetFileDescriptor(pfd, p.payloadOffset, p.payloadSize)) {
            ue.applyPayload(afd, headers(p, lastCopy));
        } catch (RuntimeException e) {
            throw new IOException("applyPayload: " + e, e);
        }
    }

    /**
     * After the last copy (Finish): update_engine switches to the updated slot (setShouldSwitchSlotOnReboot; right after
     * an install with the switch off it skips the second check and only marks the slot), its end arrives as
     * onPayloadApplicationComplete(0). @return false when the request was refused
     */
    public boolean switchSlot(File meta) {
        try {
            if (!bind()) return false;
            ue.setShouldSwitchSlotOnReboot(meta.getAbsolutePath());
            return true;
        } catch (Throwable t) {
            Log.w(Ota.TAG, "setShouldSwitchSlotOnReboot failed", t);
            return false;
        }
    }

    public void cancel() {
        try {
            if (bind()) ue.cancel();
        } catch (Throwable t) {
            Log.w(Ota.TAG, "cancel", t);
        }
    }

    /** Undo a finished-but-not-rebooted update: the next boot stays on the current slot. */
    public void revertReady() {
        try {
            if (!bind()) return;
            ue.resetShouldSwitchSlotOnReboot();
            ue.resetStatus();
        } catch (Throwable t) {
            Log.w(Ota.TAG, "revertReady", t);
        }
    }
}
